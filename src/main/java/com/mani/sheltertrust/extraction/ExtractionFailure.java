package com.mani.sheltertrust.extraction;

public final class ExtractionFailure extends RuntimeException {
    public enum Kind {
        AI_UNTRUSTED_INPUT, AI_INVALID_RESPONSE, AI_RATE_LIMITED, AI_THROTTLED,
        AI_CONFIGURATION_ERROR, AI_UNAVAILABLE, AI_TIMEOUT
    }

    private final Kind kind;
    private final Long retryAfterSeconds;

    ExtractionFailure(Kind kind, String message) {
        this(kind, message, null);
    }

    ExtractionFailure(Kind kind, String message, Long retryAfterSeconds) {
        super(message);
        this.kind = kind;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    static ExtractionFailure invalidResponse() {
        return new ExtractionFailure(Kind.AI_INVALID_RESPONSE,
                "The provider did not return a usable draft. Enter the assistance request manually or retry.");
    }

    public Kind kind() {
        return kind;
    }

    public Long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
