package com.bizpilot.sales;

import com.bizpilot.sales.SaleDtos.PriceChangedDetails;

public class SalePriceChangedException extends RuntimeException {
  private final PriceChangedDetails details;

  public SalePriceChangedException(String message, PriceChangedDetails details) {
    super(message);
    this.details = details;
  }

  public PriceChangedDetails getDetails() {
    return details;
  }
}
