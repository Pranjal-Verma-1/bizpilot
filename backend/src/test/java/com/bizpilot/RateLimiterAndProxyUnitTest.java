package com.bizpilot;

import static org.assertj.core.api.Assertions.assertThat;

import com.bizpilot.common.BusinessDateUtils;
import com.bizpilot.security.ClientIpCaptureFilter;
import com.bizpilot.security.ClientIpResolver;
import com.bizpilot.security.InMemoryRateLimiter;
import com.bizpilot.security.InMemoryRateLimiter.GroupConsumeResult;
import com.bizpilot.security.InMemoryRateLimiter.RateLimitDecision;
import com.bizpilot.security.InMemoryRateLimiter.RateLimitRule;
import com.bizpilot.security.RateLimitProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RateLimiterAndProxyUnitTest {

  private static final class MutableClock extends Clock {
    private final AtomicReference<Instant> now =
        new AtomicReference<>(Instant.parse("2026-12-14T05:30:00Z"));

    void advanceSeconds(long seconds) {
      now.updateAndGet(t -> t.plusSeconds(seconds));
    }

    @Override
    public ZoneId getZone() {
      return BusinessDateUtils.BUSINESS_ZONE;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now.get();
    }
  }

  @Test
  void concurrentTryConsumeAllowsExactLimitOnly() throws Exception {
    MutableClock clock = new MutableClock();
    RateLimitProperties props = new RateLimitProperties();
    InMemoryRateLimiter limiter = new InMemoryRateLimiter(clock, props);

    int threads = 24;
    CountDownLatch ready = new CountDownLatch(threads);
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    List<Future<RateLimitDecision>> futures = new ArrayList<>();

    for (int i = 0; i < threads; i++) {
      futures.add(
          pool.submit(
              () -> {
                ready.countDown();
                start.await();
                return limiter.tryConsume("concurrent-key", 5, Duration.ofMinutes(1));
              }));
    }

    ready.await();
    start.countDown();

    int allowedCount = 0;
    int rejectedCount = 0;
    for (Future<RateLimitDecision> f : futures) {
      RateLimitDecision decision = f.get();
      if (decision.allowed()) {
        allowedCount++;
      } else {
        rejectedCount++;
        assertThat(decision.retryAfterSeconds()).isBetween(1L, 60L);
      }
    }
    pool.shutdown();

    assertThat(allowedCount).isEqualTo(5);
    assertThat(rejectedCount).isEqualTo(19);
  }

  @Test
  void enforcesWindowRecoveryAndBoundedMemoryCapacity() {
    MutableClock clock = new MutableClock();
    RateLimitProperties props = new RateLimitProperties();
    props.setMaxEntries(100);
    InMemoryRateLimiter limiter = new InMemoryRateLimiter(clock, props);

    // Exhaust key
    for (int i = 0; i < 3; i++) {
      assertThat(limiter.tryConsume("recovery-key", 3, Duration.ofSeconds(30)).allowed()).isTrue();
    }
    RateLimitDecision blocked = limiter.tryConsume("recovery-key", 3, Duration.ofSeconds(30));
    assertThat(blocked.allowed()).isFalse();
    assertThat(blocked.retryAfterSeconds()).isEqualTo(30L);

    // Advance 12s -> Retry-After shrinks cleanly
    clock.advanceSeconds(12);
    RateLimitDecision stillBlocked = limiter.tryConsume("recovery-key", 3, Duration.ofSeconds(30));
    assertThat(stillBlocked.allowed()).isFalse();
    assertThat(stillBlocked.retryAfterSeconds()).isEqualTo(18L);

    // Advance past 30s -> recovers
    clock.advanceSeconds(19);
    assertThat(limiter.tryConsume("recovery-key", 3, Duration.ofSeconds(30)).allowed()).isTrue();

    // Flood 250 distinct keys -> memory stays bounded at <= 100 entries
    for (int i = 0; i < 250; i++) {
      limiter.tryConsume("flood:" + i, 5, Duration.ofMinutes(5));
    }
    assertThat(limiter.size()).isLessThanOrEqualTo(100);

    // Advance past expiry and purge -> empty
    clock.advanceSeconds(301);
    int purged = limiter.purgeExpired(clock.millis());
    assertThat(purged).isGreaterThan(0);
    assertThat(limiter.size()).isZero();
  }

  @Test
  void ignoresSpoofedXForwardedForFromUntrustedPeersAndParsesTrustedChainRightToLeft() {
    RateLimitProperties untrustedProps = new RateLimitProperties();
    untrustedProps.setTrustedProxies("");
    ClientIpResolver strictResolver = new ClientIpResolver(untrustedProps);

    MockHttpServletRequest directSpoof = new MockHttpServletRequest();
    directSpoof.setRemoteAddr("127.0.0.1");
    directSpoof.addHeader("X-Forwarded-For", "198.51.100.44");
    assertThat(strictResolver.resolveClientIp(directSpoof)).isEqualTo("127.0.0.1");

    RateLimitProperties proxyProps = new RateLimitProperties();
    proxyProps.setTrustedProxies("10.0.0.0/8,100.64.0.0/10");
    ClientIpResolver proxyResolver = new ClientIpResolver(proxyProps);

    // Trusted proxy forwards spoofed client header prepended on left + real client on right + edge proxy hop
    MockHttpServletRequest proxiedSpoof = new MockHttpServletRequest();
    proxiedSpoof.setRemoteAddr("10.20.30.40");
    proxiedSpoof.addHeader("X-Forwarded-For", "198.51.100.99, 203.0.113.55, 100.64.5.6");
    assertThat(proxyResolver.resolveClientIp(proxiedSpoof)).isEqualTo("203.0.113.55");

    // Non-IP hostname spoof inside XFF falls back to peer without DNS lookup
    MockHttpServletRequest hostnameSpoof = new MockHttpServletRequest();
    hostnameSpoof.setRemoteAddr("10.20.30.40");
    hostnameSpoof.addHeader("X-Forwarded-For", "spoofed.invalid.example");
    assertThat(proxyResolver.resolveClientIp(hostnameSpoof)).isEqualTo("10.20.30.40");

    // Duplicate X-Forwarded-For headers from trusted peer: walk combined list right-to-left
    MockHttpServletRequest dupHeaders = new MockHttpServletRequest();
    dupHeaders.setRemoteAddr("10.20.30.40");
    dupHeaders.addHeader("X-Forwarded-For", "198.51.100.1");
    dupHeaders.addHeader("X-Forwarded-For", "203.0.113.88, 10.9.8.7");
    assertThat(proxyResolver.resolveClientIp(dupHeaders)).isEqualTo("203.0.113.88");

    // Oversized multi-hop XFF (> 20 hops) fails closed to canonical peer
    MockHttpServletRequest tooManyHops = new MockHttpServletRequest();
    tooManyHops.setRemoteAddr("10.20.30.40");
    tooManyHops.addHeader(
        "X-Forwarded-For", String.join(", ", Collections.nCopies(25, "198.51.100.9")));
    assertThat(proxyResolver.resolveClientIp(tooManyHops)).isEqualTo("10.20.30.40");
  }

  @Test
  void activeBlockedEntriesCannotBeEvictedAndAtomicGroupsRollbackOnRejection() throws Exception {
    MutableClock clock = new MutableClock();
    RateLimitProperties props = new RateLimitProperties();
    props.setMaxEntries(100);
    InMemoryRateLimiter limiter = new InMemoryRateLimiter(clock, props);

    // Exhaust 10 attackers completely
    for (int a = 0; a < 10; a++) {
      for (int i = 0; i < 3; i++) {
        assertThat(limiter.tryConsume("blocked:" + a, 3, Duration.ofMinutes(1)).allowed()).isTrue();
      }
      assertThat(limiter.tryConsume("blocked:" + a, 3, Duration.ofMinutes(1)).allowed()).isFalse();
    }

    // Flood 200 low-count unblocked keys to trigger capacity eviction
    for (int k = 0; k < 200; k++) {
      limiter.tryConsume("noise:" + k, 10, Duration.ofMinutes(1));
    }
    assertThat(limiter.size()).isLessThanOrEqualTo(100);

    // Every single previously blocked entry MUST still be blocked (not evicted)
    for (int a = 0; a < 10; a++) {
      assertThat(limiter.tryConsume("blocked:" + a, 3, Duration.ofMinutes(1)).allowed()).isFalse();
    }

    // Fill remaining 90 slots with active blocked keys -> 101st unknown key must fail closed
    for (int b = 10; b < 100; b++) {
      assertThat(limiter.tryConsume("blocked:" + b, 1, Duration.ofMinutes(1)).allowed()).isTrue();
    }
    RateLimitDecision failClosed = limiter.tryConsume("brand-new-unknown", 5, Duration.ofMinutes(1));
    assertThat(failClosed.allowed()).isFalse();

    // Verify atomic multi-rule rollback leaves unrelated buckets untouched
    limiter.resetAll();
    GroupConsumeResult first =
        limiter.tryConsumeGroup(
            List.of(
                new RateLimitRule("user-day", 50, Duration.ofHours(24), "day", false),
                new RateLimitRule("global-min", 1, Duration.ofMinutes(1), "global", true)));
    assertThat(first.allowed()).isTrue();

    GroupConsumeResult second =
        limiter.tryConsumeGroup(
            List.of(
                new RateLimitRule("user-day", 50, Duration.ofHours(24), "day", false),
                new RateLimitRule("global-min", 1, Duration.ofMinutes(1), "global", true)));
    assertThat(second.allowed()).isFalse();
    assertThat(second.rejectedScope()).isEqualTo("global");

    // user-day MUST still have 49 remaining (count == 1), NOT 48!
    assertThat(limiter.checkLimit("user-day", 50, Duration.ofHours(24)).remaining()).isEqualTo(49);

    // Verify ClientIpCaptureFilter strips spoofable host/port/prefix/scheme headers
    ClientIpCaptureFilter filter = new ClientIpCaptureFilter();
    MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/health");
    req.setRemoteAddr("10.1.2.3");
    req.addHeader("X-Forwarded-Host", "evil.attacker.com");
    req.addHeader("X-Forwarded-Port", "9999");
    req.addHeader("Forwarded", "host=evil.attacker.com;proto=http");
    req.addHeader("X-Forwarded-Proto", "javascript");
    req.addHeader("X-Forwarded-For", "198.51.100.1");
    req.addHeader("X-Forwarded-For", "203.0.113.5");
    MockHttpServletResponse res = new MockHttpServletResponse();
    final String[] seenHost = new String[1];
    final String[] seenProto = new String[1];
    filter.doFilter(
        req,
        res,
        (wrappedReq, wrappedRes) -> {
          var httpReq = (jakarta.servlet.http.HttpServletRequest) wrappedReq;
          seenHost[0] = httpReq.getHeader("X-Forwarded-Host");
          seenProto[0] = httpReq.getHeader("X-Forwarded-Proto");
        });
    assertThat(seenHost[0]).isNull();
    assertThat(seenProto[0]).isNull();
    assertThat(req.getAttribute(ClientIpResolver.RAW_XFF_VALUES_ATTR))
        .isEqualTo(List.of("198.51.100.1", "203.0.113.5"));
  }

  @Test
  void proxyIndependentModeReportsUnavailableVerifiedIpAndFilterBlocksClientIpHeaders()
      throws Exception {
    RateLimitProperties defaultProps = new RateLimitProperties();
    assertThat(defaultProps.getClientIpMode())
        .isEqualTo(RateLimitProperties.ClientIpMode.PROXY_INDEPENDENT);

    ClientIpResolver defaultResolver = new ClientIpResolver(defaultProps);
    MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/auth/login");
    req.setRemoteAddr("10.99.0.1");
    req.addHeader("X-Forwarded-For", "198.51.100.25");
    req.addHeader("True-Client-IP", "198.51.100.26");
    req.addHeader("CF-Connecting-IP", "198.51.100.27");

    assertThat(defaultResolver.isVerifiedIpMode()).isFalse();
    assertThat(defaultResolver.resolveVerifiedClientIp(req)).isEmpty();

    ClientIpCaptureFilter filter = new ClientIpCaptureFilter();
    MockHttpServletResponse res = new MockHttpServletResponse();
    final String[] seenTrueClientIp = new String[1];
    final String[] seenCfIp = new String[1];
    filter.doFilter(
        req,
        res,
        (wrappedReq, wrappedRes) -> {
          var httpReq = (jakarta.servlet.http.HttpServletRequest) wrappedReq;
          seenTrueClientIp[0] = httpReq.getHeader("True-Client-IP");
          seenCfIp[0] = httpReq.getHeader("CF-Connecting-IP");
        });
    assertThat(seenTrueClientIp[0]).isNull();
    assertThat(seenCfIp[0]).isNull();

    RateLimitProperties verifiedProps = new RateLimitProperties();
    verifiedProps.setClientIpMode(RateLimitProperties.ClientIpMode.VERIFIED_IP);
    verifiedProps.setTrustedProxies("10.0.0.0/8");
    ClientIpResolver verifiedResolver = new ClientIpResolver(verifiedProps);
    assertThat(verifiedResolver.isVerifiedIpMode()).isTrue();
    assertThat(verifiedResolver.resolveVerifiedClientIp(req)).contains("198.51.100.25");
  }
}
