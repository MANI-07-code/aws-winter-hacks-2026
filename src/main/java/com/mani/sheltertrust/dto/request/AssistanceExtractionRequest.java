package com.mani.sheltertrust.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AssistanceExtractionRequest(@NotBlank @Size(max = MAX_DESCRIPTION_LENGTH) String description) {
    public static final int MAX_DESCRIPTION_LENGTH = 2000;

    @Override
    public String toString() {
        return "AssistanceExtractionRequest[description=<redacted>]";
    }
}
