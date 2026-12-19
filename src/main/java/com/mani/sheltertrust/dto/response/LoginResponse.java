package com.mani.sheltertrust.dto.response;

import com.mani.sheltertrust.enums.Role;
import java.time.Instant;
import java.util.UUID;

public record LoginResponse(String accessToken, String tokenType, Instant expiresAt,
                            UUID userId, String displayName, Role role, boolean passwordChangeRequired) {
    @Override
    public String toString() {
        return "LoginResponse[accessToken=<redacted>]";
    }
}
