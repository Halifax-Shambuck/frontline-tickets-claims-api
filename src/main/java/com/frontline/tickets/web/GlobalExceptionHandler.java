package com.frontline.tickets.web;

import com.frontline.tickets.exception.ErrorCode;
import com.frontline.tickets.exception.IdempotencyInFlightException;
import com.frontline.tickets.exception.IdempotencyKeyReusedException;
import com.frontline.tickets.exception.NotFoundException;
import com.frontline.tickets.exception.SoldOutException;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final String INVALID_REQUEST = "Invalid request";
    private static final String HEADER_REQUIRED = "is required";

    // `code` was added for the claim feature; existing fields are unchanged, so this is additive.
    public record ApiError(Instant timestamp, int status, String error, String message,
                           Map<String, String> fields, ErrorCode code) {}

    @ExceptionHandler(NotFoundException.class)
    public ResponseEntity<ApiError> notFound(NotFoundException ex) {
        return build(ErrorCode.NOT_FOUND, ex.getMessage(), Map.of());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> invalid(MethodArgumentNotValidException ex) {
        Map<String, String> fields = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors().forEach(f -> fields.put(f.getField(), f.getDefaultMessage()));
        return build(ErrorCode.VALIDATION_FAILED, INVALID_REQUEST, fields);
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ApiError> missingHeader(MissingRequestHeaderException ex) {
        return build(ErrorCode.VALIDATION_FAILED, INVALID_REQUEST,
                Map.of(ex.getHeaderName(), HEADER_REQUIRED));
    }

    // Raised instead of MethodArgumentNotValidException when a handler also constrains a
    // header, so body and header violations are both reported here with field-level detail.
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiError> invalidParameters(HandlerMethodValidationException ex) {
        Map<String, String> fields = new LinkedHashMap<>();
        ex.getParameterValidationResults().forEach(result -> collectErrors(result, fields));
        return build(ErrorCode.VALIDATION_FAILED, INVALID_REQUEST, fields);
    }

    @ExceptionHandler(SoldOutException.class)
    public ResponseEntity<ApiError> soldOut(SoldOutException ex) {
        return build(ErrorCode.SOLD_OUT, ex.getMessage(), Map.of());
    }

    @ExceptionHandler(IdempotencyInFlightException.class)
    public ResponseEntity<ApiError> inFlight(IdempotencyInFlightException ex) {
        return build(ErrorCode.IDEMPOTENCY_KEY_IN_FLIGHT, ex.getMessage(), Map.of());
    }

    @ExceptionHandler(IdempotencyKeyReusedException.class)
    public ResponseEntity<ApiError> keyReused(IdempotencyKeyReusedException ex) {
        return build(ErrorCode.IDEMPOTENCY_KEY_REUSED, ex.getMessage(), Map.of());
    }

    private static void collectErrors(ParameterValidationResult result,
                                      Map<String, String> fields) {
        if (result instanceof ParameterErrors errors) {
            errors.getFieldErrors().forEach(f -> fields.put(f.getField(), f.getDefaultMessage()));
            return;
        }
        String name = parameterName(result);
        result.getResolvableErrors().stream()
                .map(MessageSourceResolvable::getDefaultMessage)
                .forEach(message -> fields.putIfAbsent(name, message));
    }

    private static String parameterName(ParameterValidationResult result) {
        RequestHeader header =
                result.getMethodParameter().getParameterAnnotation(RequestHeader.class);
        if (header == null) {
            return result.getMethodParameter().getParameterName();
        }
        return header.name().isEmpty() ? header.value() : header.name();
    }

    private ResponseEntity<ApiError> build(ErrorCode code, String message,
                                           Map<String, String> fields) {
        HttpStatus status = code.status();
        return ResponseEntity.status(status)
                .body(new ApiError(Instant.now(), status.value(), status.getReasonPhrase(), message,
                        fields, code));
    }
}
