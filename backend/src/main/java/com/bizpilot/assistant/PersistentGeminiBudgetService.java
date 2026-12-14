package com.bizpilot.assistant;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * PostgreSQL-backed persistent daily Gemini request budget.
 *
 * <p>Survives single-instance container restarts and idle spin-downs on Render Free, using a
 * single atomic upsert statement guarded by {@code request_count < dailyLimit}. Resets against
 * {@code America/Los_Angeles} midnight to align with Google Gemini Developer API RPD resets.
 */
@Service
public class PersistentGeminiBudgetService {

  public static final ZoneId QUOTA_RESET_ZONE = ZoneId.of("America/Los_Angeles");

  private final JdbcTemplate jdbcTemplate;
  private final TransactionTemplate requiresNewTx;
  private final Clock clock;

  public PersistentGeminiBudgetService(
      JdbcTemplate jdbcTemplate, PlatformTransactionManager transactionManager, Clock clock) {
    this.jdbcTemplate = jdbcTemplate;
    this.requiresNewTx = new TransactionTemplate(transactionManager);
    this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    this.clock = clock;
  }

  public LocalDate currentQuotaDate() {
    return clock.instant().atZone(QUOTA_RESET_ZONE).toLocalDate();
  }

  public BudgetConsumeResult tryConsumeDailyBudget(int dailyLimit) {
    return tryConsumeDailyBudget(currentQuotaDate(), dailyLimit);
  }

  public BudgetConsumeResult tryConsumeDailyBudget(LocalDate quotaDate, int dailyLimit) {
    int normalizedLimit = Math.max(1, dailyLimit);
    Integer updatedCount =
        requiresNewTx.execute(
            status -> {
              List<Integer> rows =
                  jdbcTemplate.query(
                      "INSERT INTO gemini_daily_usage (usage_date, request_count, updated_at) "
                          + "VALUES (?, 1, NOW()) "
                          + "ON CONFLICT (usage_date) DO UPDATE "
                          + "SET request_count = gemini_daily_usage.request_count + 1, updated_at = NOW() "
                          + "WHERE gemini_daily_usage.request_count < ? "
                          + "RETURNING request_count",
                      (rs, rowNum) -> rs.getInt(1),
                      quotaDate,
                      normalizedLimit);
              return rows.isEmpty() ? null : rows.getFirst();
            });

    if (updatedCount != null) {
      return new BudgetConsumeResult(true, Math.max(0, normalizedLimit - updatedCount), 0L);
    }

    Instant now = clock.instant();
    Instant nextMidnightPt = quotaDate.plusDays(1).atStartOfDay(QUOTA_RESET_ZONE).toInstant();
    long retryAfterSeconds = Math.max(1L, Duration.between(now, nextMidnightPt).toSeconds());
    return new BudgetConsumeResult(false, 0, retryAfterSeconds);
  }

  public int getUsageCount(LocalDate businessDate) {
    Integer count =
        jdbcTemplate.query(
            "SELECT request_count FROM gemini_daily_usage WHERE usage_date = ?",
            rs -> rs.next() ? rs.getInt(1) : 0,
            businessDate);
    return count != null ? count : 0;
  }

  public void resetDate(LocalDate businessDate) {
    requiresNewTx.executeWithoutResult(
        status -> jdbcTemplate.update("DELETE FROM gemini_daily_usage WHERE usage_date = ?", businessDate));
  }

  public void resetAll() {
    requiresNewTx.executeWithoutResult(
        status -> jdbcTemplate.update("DELETE FROM gemini_daily_usage"));
  }

  public record BudgetConsumeResult(boolean allowed, int remaining, long retryAfterSeconds) {}
}
