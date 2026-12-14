package com.bizpilot.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

public class NoControlCharsValidator implements ConstraintValidator<NoControlChars, String> {

  private boolean allowNewlines;

  @Override
  public void initialize(NoControlChars constraintAnnotation) {
    this.allowNewlines = constraintAnnotation.allowNewlines();
  }

  @Override
  public boolean isValid(String value, ConstraintValidatorContext context) {
    if (value == null) {
      return true;
    }
    for (int i = 0; i < value.length(); i++) {
      char ch = value.charAt(i);
      if (ch == '\u007F') {
        return false;
      }
      if (ch < 0x20) {
        if (allowNewlines && (ch == '\n' || ch == '\r' || ch == '\t')) {
          continue;
        }
        return false;
      }
    }
    return true;
  }
}
