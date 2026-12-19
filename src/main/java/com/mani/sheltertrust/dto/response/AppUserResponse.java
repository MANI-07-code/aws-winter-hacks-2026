package com.mani.sheltertrust.dto.response;

import com.mani.sheltertrust.entities.AppUsers;
import com.mani.sheltertrust.enums.Role;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;

public record AppUserResponse(
        @NotNull UUID id,
        @NotBlank String displayName,
        @NotBlank @Email String email,
        String phoneNumber,
        @NotNull Role role,
        @NotNull Instant createdAt, boolean passwordChangeRequired
) {
    public static AppUserResponse from(AppUsers user) {
        return new AppUserResponse(user.getId(), user.getDisplayName(), user.getEmail(),
                user.getPhoneNumber(), user.getRole(), user.getCreatedAt(), user.isPasswordChangeRequired());
    }
}
