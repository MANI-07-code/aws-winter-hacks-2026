package com.mani.sheltertrust.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record LoginRequest(
        @NotBlank @Email @Size(max = 255) @Pattern(regexp = "[\\x21-\\x7E]+") String email,
        @NotBlank @Size(max = 1024) String password
) {
    @Override
    public String toString() {
        return "LoginRequest[credentials=<redacted>]";
    }
}
