package com.mani.sheltertrust.dto.request;

import com.mani.sheltertrust.enums.Role;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegisterUserRequest(
        @NotBlank @Size(max = 255) String fullName,
        @NotBlank @Size(max = 255) String email,
        String phoneNumber,
        @NotBlank @Size(min = 15, max = 1024) String initialPassword,
        @NotBlank @Size(max = 1024) String confirmPassword,
        Role role
) {
    @AssertTrue(message = "The passwords must match")
    public boolean isPasswordConfirmed() {
        return initialPassword != null && initialPassword.equals(confirmPassword);
    }

    @AssertTrue(message = "Select Outreach worker or Coordinator")
    public boolean isRegistrationRoleAllowed() {
        return role == Role.OUTREACH_WORKER || role == Role.COORDINATOR;
    }

    public CreateAppUserRequest toAccount() {
        return new CreateAppUserRequest(fullName.strip(), email.strip(), initialPassword,
                phoneNumber == null || phoneNumber.isBlank() ? null : phoneNumber.strip(), role);
    }

    @Override
    public String toString() {
        return "RegisterUserRequest[credentials=<redacted>]";
    }
}
