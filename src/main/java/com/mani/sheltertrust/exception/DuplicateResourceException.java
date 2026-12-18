package com.mani.sheltertrust.exception;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.Arrays;

public class DuplicateResourceException extends RuntimeException {
    public DuplicateResourceException(String message) {
        super(message);
    }

    public static RuntimeException translate(DataIntegrityViolationException failure, String message,
                                             String... constraints) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && Arrays.asList(constraints).contains(violation.getConstraintName())) {
                return new DuplicateResourceException(message);
            }
        }
        return failure;
    }
}
