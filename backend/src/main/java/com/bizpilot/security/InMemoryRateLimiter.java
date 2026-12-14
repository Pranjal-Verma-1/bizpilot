package com.bizpilot.security;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;

/**
 * Thread-safe, memory-bounded in-memory rate limiter using fixed per-key windows.
 *
 * <p>Protects against active-limit eviction bypasses: exhausted/blocked buckets and protected
 * global buckets are never evicted before expiration. If all slots fill with active blocked keys,
 * new unknown keys fail closed until existing windows expire.
 *
 * <p>Supports atomic multi-bucket reservation via {@link #tryConsumeGroup(List)} with full
 * rollback on any failure, plus reservation release via {@link #releaseReserved(String)}.
 */
@Service
public class InMemoryRateLimiter {

  private static final int MAX_KEY_LENGTH = 320;
  private static final long FAIL_CLOSED_RETRY_SECONDS = 5L;

  private final ConcurrentHashMap<String, Bucket> buckets = new ConcurrentHashMap<>();
  private final Object capacityLock = new Object();
  private final Clock clock;
  private final int maxEntries;

  public InMemoryRateLimiter(Clock clock, RateLimitProperties properties) {
    this.clock = clock;
    this.maxEntries = properties.getMaxEntries();
  }

  public RateLimitDecision checkLimit(String rawKey, int maxRequests, Duration window) {
    String key = normalizeKey(rawKey);
    long now = clock.millis();
    Bucket bucket = buckets.get(key);
    if (bucket == null) {
      return new RateLimitDecision(true, maxRequests, 0L);
    }
    synchronized (bucket) {
      if (bucket.expiresAtMillis <= now) {
        buckets.remove(key, bucket);
        return new RateLimitDecision(true, maxRequests, 0L);
      }
      if (bucket.count >= maxRequests) {
        return new RateLimitDecision(false, 0, computeRetryAfterSeconds(bucket.expiresAtMillis, now));
      }
      return new RateLimitDecision(true, Math.max(0, maxRequests - bucket.count), 0L);
    }
  }

  public RateLimitDecision tryConsume(String rawKey, int maxRequests, Duration window) {
    return tryConsume(rawKey, maxRequests, window, false);
  }

  public RateLimitDecision tryConsume(
      String rawKey, int maxRequests, Duration window, boolean protectedEntry) {
    String key = normalizeKey(rawKey);
    long now = clock.millis();
    long windowMillis = Math.max(1_000L, window.toMillis());

    if (!buckets.containsKey(key) && !ensureCapacityForNewKey(now)) {
      return new RateLimitDecision(false, 0, FAIL_CLOSED_RETRY_SECONDS);
    }

    final RateLimitDecision[] result = new RateLimitDecision[1];
    buckets.compute(
        key,
        (k, existing) -> {
          if (existing == null) {
            if (maxRequests <= 0) {
              result[0] = new RateLimitDecision(false, 0, Math.max(1L, windowMillis / 1000L));
              return null;
            }
            Bucket created = new Bucket(1, maxRequests, now + windowMillis, protectedEntry);
            result[0] = new RateLimitDecision(true, Math.max(0, maxRequests - 1), 0L);
            return created;
          }
          synchronized (existing) {
            existing.limit = maxRequests;
            existing.protectedEntry = existing.protectedEntry || protectedEntry;
            if (existing.expiresAtMillis <= now) {
              if (maxRequests <= 0) {
                result[0] = new RateLimitDecision(false, 0, Math.max(1L, windowMillis / 1000L));
                return null;
              }
              existing.count = 1;
              existing.expiresAtMillis = now + windowMillis;
              result[0] = new RateLimitDecision(true, Math.max(0, maxRequests - 1), 0L);
              return existing;
            }
            if (existing.count >= maxRequests) {
              result[0] =
                  new RateLimitDecision(
                      false, 0, computeRetryAfterSeconds(existing.expiresAtMillis, now));
              return existing;
            }
            existing.count++;
            result[0] = new RateLimitDecision(true, Math.max(0, maxRequests - existing.count), 0L);
            return existing;
          }
        });
    return result[0];
  }

  /**
   * Atomically attempts to consume all specified rules. If any rule is rejected, any rules consumed
   * earlier in the list are rolled back immediately so blocked requests never burn unrelated quotas.
   */
  public GroupConsumeResult tryConsumeGroup(List<RateLimitRule> rules) {
    List<String> acquiredKeys = new ArrayList<>(rules.size());
    for (RateLimitRule rule : rules) {
      RateLimitDecision decision =
          tryConsume(rule.key(), rule.maxRequests(), rule.window(), rule.protectedEntry());
      if (!decision.allowed()) {
        for (int i = acquiredKeys.size() - 1; i >= 0; i--) {
          releaseReserved(acquiredKeys.get(i));
        }
        return new GroupConsumeResult(false, rule.scope(), decision.retryAfterSeconds());
      }
      acquiredKeys.add(rule.key());
    }
    return new GroupConsumeResult(true, null, 0L);
  }

  /** Decrements a previously reserved slot (e.g. rollback on group rejection or successful auth). */
  public void releaseReserved(String rawKey) {
    if (rawKey == null) {
      return;
    }
    String key = normalizeKey(rawKey);
    buckets.computeIfPresent(
        key,
        (k, existing) -> {
          synchronized (existing) {
            if (existing.count <= 1) {
              return null;
            }
            existing.count--;
            return existing;
          }
        });
  }

  public void reset(String rawKey) {
    if (rawKey != null) {
      buckets.remove(normalizeKey(rawKey));
    }
  }

  public void resetAll() {
    buckets.clear();
  }

  public int size() {
    return buckets.size();
  }

  private boolean ensureCapacityForNewKey(long now) {
    if (buckets.size() < maxEntries) {
      return true;
    }
    synchronized (capacityLock) {
      if (buckets.size() < maxEntries) {
        return true;
      }
      purgeExpired(now);
      if (buckets.size() < maxEntries) {
        return true;
      }

      // Evict ONLY non-protected, non-exhausted entries so attackers cannot evict active blocks.
      int targetSize = Math.max(1, (int) (maxEntries * 0.9));
      int toEvict = Math.max(1, buckets.size() - targetSize);

      List<EvictionCandidate> candidates = new ArrayList<>();
      for (Map.Entry<String, Bucket> entry : buckets.entrySet()) {
        Bucket b = entry.getValue();
        synchronized (b) {
          if (!b.protectedEntry && b.count < b.limit) {
            candidates.add(new EvictionCandidate(entry.getKey(), b.count, b.expiresAtMillis));
          }
        }
      }

      candidates.sort(
          Comparator.comparingInt(EvictionCandidate::count)
              .thenComparingLong(EvictionCandidate::expiresAtMillis));

      int evicted = 0;
      for (EvictionCandidate candidate : candidates) {
        if (evicted >= toEvict) {
          break;
        }
        buckets.remove(candidate.key());
        evicted++;
      }

      return buckets.size() < maxEntries;
    }
  }

  public int purgeExpired(long nowMillis) {
    int removed = 0;
    Iterator<Map.Entry<String, Bucket>> it = buckets.entrySet().iterator();
    while (it.hasNext()) {
      Map.Entry<String, Bucket> entry = it.next();
      Bucket b = entry.getValue();
      synchronized (b) {
        if (b.expiresAtMillis <= nowMillis) {
          it.remove();
          removed++;
        }
      }
    }
    return removed;
  }

  private static long computeRetryAfterSeconds(long expiresAtMillis, long nowMillis) {
    long remainingMs = Math.max(1L, expiresAtMillis - nowMillis);
    return Math.max(1L, (remainingMs + 999L) / 1000L);
  }

  private static String normalizeKey(String rawKey) {
    if (rawKey == null || rawKey.isEmpty()) {
      return "unknown";
    }
    return rawKey.length() > MAX_KEY_LENGTH ? rawKey.substring(0, MAX_KEY_LENGTH) : rawKey;
  }

  public record RateLimitDecision(boolean allowed, int remaining, long retryAfterSeconds) {}

  public record RateLimitRule(
      String key, int maxRequests, Duration window, String scope, boolean protectedEntry) {}

  public record GroupConsumeResult(boolean allowed, String rejectedScope, long retryAfterSeconds) {}

  private record EvictionCandidate(String key, int count, long expiresAtMillis) {}

  private static final class Bucket {
    int count;
    int limit;
    long expiresAtMillis;
    boolean protectedEntry;

    Bucket(int count, int limit, long expiresAtMillis, boolean protectedEntry) {
      this.count = count;
      this.limit = limit;
      this.expiresAtMillis = expiresAtMillis;
      this.protectedEntry = protectedEntry;
    }
  }
}
