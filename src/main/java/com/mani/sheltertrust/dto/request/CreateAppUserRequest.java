package com.mani.sheltertrust.dto.request;

import com.mani.sheltertrust.enums.Role;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.Locale;

/**
 * Email addresses use printable ASCII without spaces and are stored in lowercase.
 */
public record CreateAppUserRequest(
        @NotBlank @Size(max = 255) String displayName,
        @NotBlank @Email @Size(max = 255)
        @Pattern(regexp = "[\\x21-\\x7E]+", message = "Email must use printable ASCII without spaces")
        String email,
        String password,
        @Pattern(regexp = "^\\+?[0-9]{7,15}$") String phoneNumber,
        @NotNull Role role
) {
    public CreateAppUserRequest {
        if (email != null && email.chars().allMatch(character -> character < 128)) {
            email = email.toLowerCase(Locale.ROOT);
        }
    }

    @AssertTrue(message = "Password must be nonblank and at most 1024 characters when supplied")
    public boolean isPasswordValid() {
        return password == null || (!password.isBlank() && password.length() <= 1024);
    }

    @Override
    public String toString() {
        return "CreateAppUserRequest[password=<redacted>]";
    }
}
