package com.bizpilot.auth;

import com.bizpilot.auth.AuthDtos.AuthSessionResponse;
import com.bizpilot.auth.AuthDtos.LoginRequest;
import com.bizpilot.auth.AuthDtos.RegisterRequest;
import com.bizpilot.auth.AuthDtos.UserSummary;
import com.bizpilot.security.BizPilotUserDetails;
import com.bizpilot.security.ClientIpResolver;
import com.bizpilot.security.InMemoryRateLimiter;
import com.bizpilot.security.InMemoryRateLimiter.GroupConsumeResult;
import com.bizpilot.security.InMemoryRateLimiter.RateLimitRule;
import com.bizpilot.security.RateLimitExceededException;
import com.bizpilot.security.RateLimitProperties;
import com.bizpilot.user.UserEntity;
import com.bizpilot.user.UserRepository;
import com.bizpilot.workspace.WorkspaceDtos.WorkspaceSummary;
import com.bizpilot.workspace.WorkspaceRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class AuthService {

  private final UserRepository userRepository;
  private final WorkspaceRepository workspaceRepository;
  private final PasswordEncoder passwordEncoder;
  private final AuthenticationManager authenticationManager;
  private final SecurityContextRepository securityContextRepository;
  private final InMemoryRateLimiter rateLimiter;
  private final ClientIpResolver clientIpResolver;
  private final RateLimitProperties rateLimitProperties;
  private final TransactionTemplate writeTransactionTemplate;
  private final Semaphore authConcurrencySemaphore;
  private final Semaphore authTotalAdmissionSemaphore;
  private final long authQueueTimeoutMillis;

  public AuthService(
      UserRepository userRepository,
      WorkspaceRepository workspaceRepository,
      PasswordEncoder passwordEncoder,
      AuthenticationManager authenticationManager,
      SecurityContextRepository securityContextRepository,
      InMemoryRateLimiter rateLimiter,
      ClientIpResolver clientIpResolver,
      RateLimitProperties rateLimitProperties,
      PlatformTransactionManager transactionManager) {
    this.userRepository = userRepository;
    this.workspaceRepository = workspaceRepository;
    this.passwordEncoder = passwordEncoder;
    this.authenticationManager = authenticationManager;
    this.securityContextRepository = securityContextRepository;
    this.rateLimiter = rateLimiter;
    this.clientIpResolver = clientIpResolver;
    this.rateLimitProperties = rateLimitProperties;
    this.writeTransactionTemplate = new TransactionTemplate(transactionManager);
    RateLimitProperties.AuthConcurrencyLimits concurrency =
        rateLimitProperties.getAuthConcurrency();
    int maxInFlight = concurrency.getMaxInFlight();
    int maxQueued = concurrency.getMaxQueued();
    this.authConcurrencySemaphore = new Semaphore(maxInFlight, true);
    this.authTotalAdmissionSemaphore = new Semaphore(maxInFlight + maxQueued, true);
    this.authQueueTimeoutMillis = concurrency.getAcquireTimeout().toMillis();
  }

  public AuthSessionResponse register(
      RegisterRequest request, HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
    Optional<String> verifiedClientIp = clientIpResolver.resolveVerifiedClientIp(httpRequest);
    RateLimitProperties.RegisterLimits registerLimits = rateLimitProperties.getRegister();
    List<RateLimitRule> registerRules = new ArrayList<>(2);
    registerRules.add(
        new RateLimitRule(
            "register:global",
            registerLimits.getGlobalMaxRequests(),
            registerLimits.getGlobalWindow(),
            "register",
            true));
    verifiedClientIp.ifPresent(
        ip ->
            registerRules.add(
                new RateLimitRule(
                    "register:ip:" + ip,
                    registerLimits.getMaxRequestsPerIp(),
                    registerLimits.getWindow(),
                    "register",
                    false)));

    GroupConsumeResult registerDecision = rateLimiter.tryConsumeGroup(registerRules);
    if (!registerDecision.allowed()) {
      throw new RateLimitExceededException(
          registerDecision.retryAfterSeconds(),
          "register",
          "Too many registration attempts. Please wait "
              + registerDecision.retryAfterSeconds()
              + " seconds before trying again.");
    }

    String normalizedEmail = normalizeEmail(request.email());
    String trimmedName = request.fullName().trim();

    // Check email uniqueness in a short autocommit read BEFORE waiting on or running BCrypt.
    if (userRepository.existsByEmail(normalizedEmail)) {
      throw new DuplicateEmailException(
          "An account with this email already exists. Sign in instead.");
    }

    // Do NOT hold a PostgreSQL connection while waiting on semaphore or executing BCrypt strength 12.
    acquireAuthPermit("register", () -> releaseRules(registerRules));
    String encodedPassword;
    try {
      encodedPassword = passwordEncoder.encode(request.password());
    } finally {
      releaseAuthPermit();
    }

    UserEntity saved;
    try {
      saved =
          writeTransactionTemplate.execute(
              status ->
                  userRepository.saveAndFlush(
                      new UserEntity(
                          UUID.randomUUID(), trimmedName, normalizedEmail, encodedPassword)));
    } catch (DataIntegrityViolationException ex) {
      throw new DuplicateEmailException(
          "An account with this email already exists. Sign in instead.");
    }

    if (httpRequest.getSession(false) != null) {
      httpRequest.changeSessionId();
    }
    BizPilotUserDetails principal = new BizPilotUserDetails(saved);
    Authentication auth =
        UsernamePasswordAuthenticationToken.authenticated(
            principal, null, principal.getAuthorities());
    persistSession(auth, httpRequest, httpResponse);

    return new AuthSessionResponse(
        new UserSummary(saved.getId(), saved.getFullName(), saved.getEmail()), null);
  }

  public AuthSessionResponse login(
      LoginRequest request, HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
    String normalizedEmail = normalizeEmail(request.email());
    Optional<String> verifiedClientIp = clientIpResolver.resolveVerifiedClientIp(httpRequest);
    RateLimitProperties.LoginLimits loginLimits = rateLimitProperties.getLogin();
    Duration window = loginLimits.getWindow();

    String globalKey = "login:global:failed";
    String acctKey = "login:acct:" + normalizedEmail;

    List<RateLimitRule> loginRules = new ArrayList<>(4);
    loginRules.add(
        new RateLimitRule(
            globalKey,
            loginLimits.getGlobalMaxFailedPerMinute(),
            Duration.ofMinutes(1),
            "login",
            true));

    if (verifiedClientIp.isPresent()) {
      String clientIp = verifiedClientIp.get();
      String ipKey = "login:ip:" + clientIp;
      String ipAcctKey = "login:ip-acct:" + clientIp + ":" + normalizedEmail;
      loginRules.add(new RateLimitRule(ipKey, loginLimits.getMaxFailedPerIp(), window, "login", false));
      loginRules.add(
          new RateLimitRule(
              ipAcctKey, loginLimits.getMaxFailedPerIpAndAccount(), window, "login", false));
      loginRules.add(
          new RateLimitRule(
              acctKey, loginLimits.getMaxFailedPerAccount(), window, "login", false));
    } else {
      // Proxy-independent mode: do NOT collapse unrelated visitors behind one shared proxy IP.
      loginRules.add(
          new RateLimitRule(
              acctKey,
              loginLimits.getMaxFailedPerAccountProxyIndependent(),
              window,
              "login",
              false));
    }

    // Atomically reserve attempt slots BEFORE running BCrypt so simultaneous bursts cannot bypass
    // limits via TOCTOU races or trigger parallel BCrypt CPU exhaustion.
    GroupConsumeResult reservation = rateLimiter.tryConsumeGroup(loginRules);
    if (!reservation.allowed()) {
      throw new RateLimitExceededException(
          reservation.retryAfterSeconds(),
          "login",
          "Too many failed sign-in attempts. Please wait "
              + reservation.retryAfterSeconds()
              + " seconds before trying again.");
    }

    acquireAuthPermit("login", () -> releaseRules(loginRules));

    Authentication auth;
    try {
      auth =
          authenticationManager.authenticate(
              UsernamePasswordAuthenticationToken.unauthenticated(
                  normalizedEmail, request.password()));
    } catch (AuthenticationException ex) {
      throw new InvalidCredentialsException("Incorrect email or password.");
    } finally {
      releaseAuthPermit();
    }

    // Successful authentication does not consume failed-attempt quotas.
    rateLimiter.releaseReserved(globalKey);
    if (verifiedClientIp.isPresent()) {
      String clientIp = verifiedClientIp.get();
      rateLimiter.releaseReserved("login:ip:" + clientIp);
      rateLimiter.releaseReserved(acctKey);
      rateLimiter.reset("login:ip-acct:" + clientIp + ":" + normalizedEmail);
    } else {
      rateLimiter.reset(acctKey);
    }

    if (httpRequest.getSession(false) != null) {
      httpRequest.changeSessionId();
    }
    persistSession(auth, httpRequest, httpResponse);

    BizPilotUserDetails principal = (BizPilotUserDetails) auth.getPrincipal();
    WorkspaceSummary workspace =
        workspaceRepository
            .findByOwnerId(principal.getUserId())
            .map(w -> new WorkspaceSummary(w.getId(), w.getBusinessName(), w.getCreatedAt()))
            .orElse(null);

    return new AuthSessionResponse(
        new UserSummary(principal.getUserId(), principal.getFullName(), principal.getEmail()),
        workspace);
  }

  @Transactional(readOnly = true)
  public AuthSessionResponse currentSession(BizPilotUserDetails principal) {
    WorkspaceSummary workspace =
        workspaceRepository
            .findByOwnerId(principal.getUserId())
            .map(w -> new WorkspaceSummary(w.getId(), w.getBusinessName(), w.getCreatedAt()))
            .orElse(null);

    return new AuthSessionResponse(
        new UserSummary(principal.getUserId(), principal.getFullName(), principal.getEmail()),
        workspace);
  }

  private void releaseRules(List<RateLimitRule> rules) {
    for (RateLimitRule rule : rules) {
      rateLimiter.releaseReserved(rule.key());
    }
  }

  private void acquireAuthPermit(String scope, Runnable onRejectedRollback) {
    if (!authTotalAdmissionSemaphore.tryAcquire()) {
      onRejectedRollback.run();
      throw new RateLimitExceededException(
          2L,
          scope,
          "Authentication service is busy. Please wait a couple of seconds and try again.");
    }
    boolean acquiredExecutionPermit = false;
    try {
      acquiredExecutionPermit =
          authConcurrencySemaphore.tryAcquire(authQueueTimeoutMillis, TimeUnit.MILLISECONDS);
      if (!acquiredExecutionPermit) {
        onRejectedRollback.run();
        throw new RateLimitExceededException(
            3L,
            scope,
            "Authentication service is busy. Please wait 3 seconds before trying again.");
      }
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      onRejectedRollback.run();
      throw new RateLimitExceededException(
          2L, scope, "Authentication interrupted. Please try again shortly.");
    } finally {
      if (!acquiredExecutionPermit) {
        authTotalAdmissionSemaphore.release();
      }
    }
  }

  private void releaseAuthPermit() {
    authConcurrencySemaphore.release();
    authTotalAdmissionSemaphore.release();
  }

  private void persistSession(
      Authentication auth, HttpServletRequest request, HttpServletResponse response) {
    request.getSession(true);
    SecurityContext context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(auth);
    SecurityContextHolder.setContext(context);
    securityContextRepository.saveContext(context, request, response);
  }

  private static String normalizeEmail(String email) {
    return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
  }
}
