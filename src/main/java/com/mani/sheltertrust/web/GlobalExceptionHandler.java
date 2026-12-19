package com.mani.sheltertrust.web;

import com.mani.sheltertrust.dto.response.ApiError;
import com.mani.sheltertrust.location.LocationFailure;
import com.mani.sheltertrust.extraction.ExtractionFailure;
import com.mani.sheltertrust.security.AuthenticationService.IncorrectCurrentPassword;
import com.mani.sheltertrust.security.LoginRateLimiter;
import com.mani.sheltertrust.dto.response.ApiError.FieldViolation;
import com.mani.sheltertrust.exception.DuplicateResourceException;
import com.mani.sheltertrust.exception.InvalidBusinessOperationException;
import com.mani.sheltertrust.exception.ResourceNotFoundException;
import com.mani.sheltertrust.exception.UnauthorizedOperationException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;

@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger LOG = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(IncorrectCurrentPassword.class)
    ResponseEntity<ApiError> incorrectCurrentPassword(HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST, "INVALID_CURRENT_PASSWORD", "Current password is incorrect", request);
    }

    @ExceptionHandler(AuthenticationException.class)
    ResponseEntity<ApiError> authentication(HttpServletRequest request) {
        return error(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Invalid email or password", request);
    }

    @ExceptionHandler({UnauthorizedOperationException.class, AccessDeniedException.class})
    ResponseEntity<ApiError> forbidden(HttpServletRequest request) {
        return error(HttpStatus.FORBIDDEN, "FORBIDDEN", "You are not authorized to perform this operation", request);
    }

    @ExceptionHandler({ResourceNotFoundException.class, NoResourceFoundException.class})
    ResponseEntity<ApiError> notFound(HttpServletRequest request) {
        return error(HttpStatus.NOT_FOUND, "NOT_FOUND", "Resource not found", request);
    }

    @ExceptionHandler(DuplicateResourceException.class)
    ResponseEntity<ApiError> duplicate(DuplicateResourceException failure, HttpServletRequest request) {
        return error(HttpStatus.CONFLICT, "DUPLICATE_RESOURCE", failure.getMessage(), request);
    }

    @ExceptionHandler(InvalidBusinessOperationException.class)
    ResponseEntity<ApiError> business(InvalidBusinessOperationException failure, HttpServletRequest request) {
        return error(HttpStatus.CONFLICT, "BUSINESS_CONFLICT", failure.getMessage(), request);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ApiError> integrity(HttpServletRequest request) {
        return error(HttpStatus.CONFLICT, "DATA_CONFLICT", "The requested change conflicts with existing data", request);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiError> invalidFields(MethodArgumentNotValidException failure, HttpServletRequest request) {
        List<FieldViolation> fields = failure.getBindingResult().getFieldErrors().stream()
                .map(field -> new FieldViolation(field.getField(), field.getDefaultMessage())).distinct().toList();
        return validation(fields, request);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    ResponseEntity<ApiError> constraint(ConstraintViolationException failure, HttpServletRequest request) {
        var fields = failure.getConstraintViolations().stream()
                .map(error -> new FieldViolation(error.getPropertyPath().toString(), error.getMessage()))
                .distinct().toList();
        return validation(fields, request);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
            HandlerMethodValidationException.class})
    ResponseEntity<ApiError> malformed(HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Request format or fields are invalid", request);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ApiError> unsupportedMethod(HttpServletRequest request) {
        return error(HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED", "HTTP method is not supported", request);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<ApiError> unsupportedMedia(HttpServletRequest request) {
        return error(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE", "Send a supported request content type", request);
    }

    @ExceptionHandler(LoginRateLimiter.LimitExceeded.class)
    ResponseEntity<ApiError> credentialsThrottled(LoginRateLimiter.LimitExceeded failure, HttpServletRequest request) {
        boolean changingPassword = request.getRequestURI().endsWith("/auth/password");
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header("Retry-After", Long.toString(failure.retryAfterSeconds()))
                .body(ApiError.of(HttpStatus.TOO_MANY_REQUESTS, changingPassword ? "PASSWORD_CHANGE_RATE_LIMITED" : "LOGIN_RATE_LIMITED",
                        changingPassword ? "Too many password change attempts. Try again later" : "Too many login attempts. Try again later", request));
    }

    @ExceptionHandler(LocationFailure.class)
    ResponseEntity<ApiError> location(LocationFailure failure, HttpServletRequest request) {
        HttpStatus status = switch (failure.kind()) {
            case COORDINATES_REQUIRED, ROUTE_UNREACHABLE, LOCATION_LIMIT_EXCEEDED -> HttpStatus.UNPROCESSABLE_ENTITY;
            case LOCATION_STALE -> HttpStatus.CONFLICT;
            case LOCATION_THROTTLED -> HttpStatus.TOO_MANY_REQUESTS;
            case LOCATION_TIMEOUT -> HttpStatus.GATEWAY_TIMEOUT;
            case LOCATION_DISABLED, LOCATION_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
        };
        return error(status, failure.kind().name(), failure.getMessage(), request);
    }

    @ExceptionHandler(ExtractionFailure.class)
    ResponseEntity<ApiError> extraction(ExtractionFailure failure, HttpServletRequest request) {
        HttpStatus status = switch (failure.kind()) {
            case AI_UNTRUSTED_INPUT -> HttpStatus.valueOf(422);
            case AI_INVALID_RESPONSE -> HttpStatus.BAD_GATEWAY;
            case AI_RATE_LIMITED, AI_THROTTLED -> HttpStatus.TOO_MANY_REQUESTS;
            case AI_CONFIGURATION_ERROR, AI_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
            case AI_TIMEOUT -> HttpStatus.GATEWAY_TIMEOUT;
        };
        var response = ResponseEntity.status(status);
        if (failure.retryAfterSeconds() != null) {
            response.header("Retry-After", Long.toString(failure.retryAfterSeconds()));
        }
        return response.body(ApiError.of(status, failure.kind().name(), failure.getMessage(), request));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> unexpected(Exception failure, HttpServletRequest request) {
        LOG.error("Unexpected API failure of type {}", failure.getClass().getName());
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "An unexpected error occurred", request);
    }

    private static ResponseEntity<ApiError> validation(List<FieldViolation> fields, HttpServletRequest request) {
        var base = ApiError.of(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "One or more fields are invalid", request);
        return ResponseEntity.badRequest().body(new ApiError(base.timestamp(), base.status(), base.code(),
                base.message(), base.path(), fields));
    }

    private static ResponseEntity<ApiError> error(HttpStatus status, String code, String message,
                                                  HttpServletRequest request) {
        return ResponseEntity.status(status).body(ApiError.of(status, code, message, request));
    }
}
