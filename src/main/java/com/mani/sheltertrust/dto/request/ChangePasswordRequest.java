package com.mani.sheltertrust.dto.request;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ChangePasswordRequest(
        @NotBlank @Size(max = 1024) String currentPassword,
        @NotBlank @Size(min = 15, max = 1024) String newPassword,
        @NotBlank @Size(max = 1024) String confirmPassword
) {
    @AssertTrue(message = "The new passwords must match")
    public boolean isPasswordConfirmed() {
        return newPassword != null && newPassword.equals(confirmPassword);
    }

    @AssertTrue(message = "The new password must differ from the current password")
    public boolean isPasswordDifferent() {
        return newPassword == null || !newPassword.equals(currentPassword);
    }

    @Override
    public String toString() {
        return "ChangePasswordRequest[credentials=<redacted>]";
    }
}
