package com.bizpilot.common;

import com.bizpilot.assistant.AssistantProviderUnavailableException;
import com.bizpilot.assistant.InvalidAssistantRequestException;
import com.bizpilot.auth.DuplicateEmailException;
import com.bizpilot.auth.InvalidCredentialsException;
import com.bizpilot.customers.CustomerNotFoundException;
import com.bizpilot.inventory.DuplicateSkuException;
import com.bizpilot.inventory.InsufficientStockException;
import com.bizpilot.inventory.InvalidStockAdjustmentException;
import com.bizpilot.inventory.ProductNotFoundException;
import com.bizpilot.sales.CustomerRequiredForCreditException;
import com.bizpilot.sales.DuplicateRequestIdConflictException;
import com.bizpilot.sales.InvalidSalePaymentException;
import com.bizpilot.sales.ReceiptPaymentConflictException;
import com.bizpilot.sales.SaleInsufficientStockException;
import com.bizpilot.sales.SaleNotFoundException;
import com.bizpilot.sales.SalePriceChangedException;
import com.bizpilot.suppliers.SupplierNotFoundException;
import com.bizpilot.workspace.WorkspaceAccessDeniedException;
import com.bizpilot.workspace.WorkspaceAlreadyExistsException;
import com.bizpilot.workspace.WorkspaceNotFoundException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class GlobalExceptionHandler {

  @ExceptionHandler(DuplicateEmailException.class)
  public ResponseEntity<ApiError> handleDuplicateEmail(DuplicateEmailException ex) {
    return ResponseEntity.status(HttpStatus.CONFLICT)
        .body(new ApiError("EMAIL_EXISTS", ex.getMessage()));
  }

  @ExceptionHandler(InvalidCredentialsException.class)
  public ResponseEntity<ApiError> handleInvalidCredentials(InvalidCredentialsException ex) {
    return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
        .body(new ApiError("INVALID_CREDENTIALS", ex.getMessage()));
  }

  @ExceptionHandler(WorkspaceAlreadyExistsException.class)
  public ResponseEntity<ApiError> handleWorkspaceExists(WorkspaceAlreadyExistsException ex) {
    return ResponseEntity.status(HttpStatus.CONFLICT)
        .body(new ApiError("WORKSPACE_EXISTS", ex.getMessage()));
  }

  @ExceptionHandler(WorkspaceAccessDeniedException.class)
  public ResponseEntity<ApiError> handleWorkspaceForbidden(WorkspaceAccessDeniedException ex) {
    return ResponseEntity.status(HttpStatus.FORBIDDEN)
        .body(new ApiError("WORKSPACE_FORBIDDEN", ex.getMessage()));
  }

  @ExceptionHandler(WorkspaceNotFoundException.class)
  public ResponseEntity<ApiError> handleWorkspaceNotFound(WorkspaceNotFoundException ex) {
    return ResponseEntity.status(HttpStatus.NOT_FOUND)
        .body(new ApiError("WORKSPACE_NOT_FOUND", ex.getMessage()));
  }

  @ExceptionHandler(DuplicateSkuException.class)
  public ResponseEntity<ApiError> handleDuplicateSku(DuplicateSkuException ex) {
    return ResponseEntity.status(HttpStatus.CONFLICT)
        .body(new ApiError("DUPLICATE_SKU", ex.getMessage()));
  }

  @ExceptionHandler(InsufficientStockException.class)
  public ResponseEntity<ApiError> handleInsufficientStock(InsufficientStockException ex) {
    return ResponseEntity.status(HttpStatus.CONFLICT)
        .body(new ApiError("INSUFFICIENT_STOCK", ex.getMessage()));
  }

  @ExceptionHandler(InvalidStockAdjustmentException.class)
  public ResponseEntity<ApiError> handleInvalidAdjustment(InvalidStockAdjustmentException ex) {
    return ResponseEntity.status(HttpStatus.BAD_REQUEST)
        .body(new ApiError("INVALID_ADJUSTMENT", ex.getMessage()));
  }

  @ExceptionHandler(ProductNotFoundException.class)
  public ResponseEntity<ApiError> handleProductNotFound(ProductNotFoundException ex) {
    return ResponseEntity.status(HttpStatus.NOT_FOUND)
        .body(new ApiError("PRODUCT_NOT_FOUND", ex.getMessage()));
  }

  @ExceptionHandler(SaleNotFoundException.class)
  public ResponseEntity<ApiError> handleSaleNotFound(SaleNotFoundException ex) {
    return ResponseEntity.status(HttpStatus.NOT_FOUND)
        .body(new ApiError("SALE_NOT_FOUND", ex.getMessage()));
  }

  @ExceptionHandler(SalePriceChangedException.class)
  public ResponseEntity<ApiError> handleSalePriceChanged(SalePriceChangedException ex) {
    return ResponseEntity.status(HttpStatus.CONFLICT)
        .body(new ApiError("PRICE_CHANGED", ex.getMessage(), Map.of(), ex.getDetails()));
  }

  @ExceptionHandler(SaleInsufficientStockException.class)
  public ResponseEntity<ApiError> handleSaleInsufficientStock(SaleInsufficientStockException ex) {
    return ResponseEntity.status(HttpStatus.CONFLICT)
        .body(new ApiError("INSUFFICIENT_STOCK", ex.getMessage(), Map.of(), ex.getDetails()));
  }

  @ExceptionHandler(CustomerNotFoundException.class)
  public ResponseEntity<ApiError> handleCustomerNotFound(CustomerNotFoundException ex) {
    return ResponseEntity.status(HttpStatus.NOT_FOUND)
        .body(new ApiError("CUSTOMER_NOT_FOUND", ex.getMessage()));
  }

  @ExceptionHandler(SupplierNotFoundException.class)
  public ResponseEntity<ApiError> handleSupplierNotFound(SupplierNotFoundException ex) {
    return ResponseEntity.status(HttpStatus.NOT_FOUND)
        .body(new ApiError("SUPPLIER_NOT_FOUND", ex.getMessage()));
  }

  @ExceptionHandler(CustomerRequiredForCreditException.class)
  public ResponseEntity<ApiError> handleCustomerRequired(CustomerRequiredForCreditException ex) {
    return ResponseEntity.status(HttpStatus.BAD_REQUEST)
        .body(new ApiError("CUSTOMER_REQUIRED", ex.getMessage()));
  }

  @ExceptionHandler(InvalidSalePaymentException.class)
  public ResponseEntity<ApiError> handleInvalidSalePayment(InvalidSalePaymentException ex) {
    return ResponseEntity.status(HttpStatus.BAD_REQUEST)
        .body(new ApiError("INVALID_PAYMENT", ex.getMessage()));
  }

  @ExceptionHandler(DuplicateRequestIdConflictException.class)
  public ResponseEntity<ApiError> handleRequestIdConflict(DuplicateRequestIdConflictException ex) {
    return ResponseEntity.status(HttpStatus.CONFLICT)
        .body(new ApiError("REQUEST_ID_CONFLICT", ex.getMessage()));
  }

  @ExceptionHandler(ReceiptPaymentConflictException.class)
  public ResponseEntity<ApiError> handleReceiptPaymentConflict(ReceiptPaymentConflictException ex) {
    return ResponseEntity.status(HttpStatus.CONFLICT)
        .body(new ApiError(ex.getCode(), ex.getMessage()));
  }

  @ExceptionHandler(InvalidAssistantRequestException.class)
  public ResponseEntity<ApiError> handleInvalidAssistantRequest(
      InvalidAssistantRequestException ex) {
    return ResponseEntity.status(HttpStatus.BAD_REQUEST)
        .body(new ApiError("INVALID_QUESTION", ex.getMessage()));
  }

  @ExceptionHandler(AssistantProviderUnavailableException.class)
  public ResponseEntity<ApiError> handleAssistantProviderUnavailable(
      AssistantProviderUnavailableException ex) {
    return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
        .body(new ApiError("GEMINI_UNAVAILABLE", ex.getMessage()));
  }

  @ExceptionHandler(HttpMessageNotReadableException.class)
  public ResponseEntity<ApiError> handleMalformedPayload() {
    return ResponseEntity.status(HttpStatus.BAD_REQUEST)
        .body(new ApiError("INVALID_PAYLOAD", "Please enter valid numbers and text."));
  }

  @ExceptionHandler(MethodArgumentNotValidException.class)
  public ResponseEntity<ApiError> handleValidation(MethodArgumentNotValidException ex) {
    Map<String, String> fieldErrors = new LinkedHashMap<>();
    for (FieldError error : ex.getBindingResult().getFieldErrors()) {
      fieldErrors.putIfAbsent(error.getField(), error.getDefaultMessage());
    }
    String firstMessage =
        fieldErrors.values().stream().findFirst().orElse("Please check the highlighted fields.");
    return ResponseEntity.status(HttpStatus.BAD_REQUEST)
        .body(new ApiError("VALIDATION_ERROR", firstMessage, fieldErrors));
  }

  @ExceptionHandler(MethodArgumentTypeMismatchException.class)
  public ResponseEntity<ApiError> handleTypeMismatch() {
    return ResponseEntity.status(HttpStatus.BAD_REQUEST)
        .body(new ApiError("INVALID_ID", "Invalid workspace identifier."));
  }

  @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
  public ResponseEntity<ApiError> handleNotFound() {
    return ResponseEntity.status(HttpStatus.NOT_FOUND)
        .body(new ApiError("NOT_FOUND", "The requested resource was not found."));
  }
}
