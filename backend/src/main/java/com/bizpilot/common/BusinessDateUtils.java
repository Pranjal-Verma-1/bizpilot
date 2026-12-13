package com.bizpilot.common;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

public final class BusinessDateUtils {
  public static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Kolkata");

  private BusinessDateUtils() {}

  public static LocalDate today(Clock clock) {
    return clock.instant().atZone(BUSINESS_ZONE).toLocalDate();
  }

  public static boolean isOverdue(
      BigDecimal balanceDue, LocalDate dueDate, LocalDate businessDate) {
    return balanceDue != null
        && balanceDue.compareTo(BigDecimal.ZERO) > 0
        && dueDate != null
        && businessDate.isAfter(dueDate);
  }
}
