package com.mani.sheltertrust.dto.response;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;

import java.time.Instant;
import java.util.List;

public record ApiError(Instant timestamp, int status, String code, String message, String path,
                       List<FieldViolation> fieldErrors) {
    public static ApiError of(HttpStatus status, String code, String message, HttpServletRequest request) {
        return new ApiError(Instant.now(), status.value(), code, message, request.getRequestURI(), List.of());
    }

    public record FieldViolation(String field, String message) {
    }
}
