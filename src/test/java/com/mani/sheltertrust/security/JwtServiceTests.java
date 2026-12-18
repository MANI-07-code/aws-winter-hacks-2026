package com.mani.sheltertrust.security;

import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTests {
    @Test
    void rejectsMissingMalformedAndShortSigningSecrets() {
        String shortKey = Base64.getEncoder().encodeToString(new SecureRandom().generateSeed(16));
        for (String invalid : new String[]{"", "invalid/base64!", shortKey}) {
            assertThatThrownBy(() -> new JwtService(invalid, "sheltertrust-test", 900))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("JWT_SIGNING_SECRET");
        }
    }

    @Test
    void rejectsInvalidLifetimeAndEmptyIssuer() {
        String strongKey = Base64.getEncoder().encodeToString(new SecureRandom().generateSeed(32));
        assertThatThrownBy(() -> new JwtService(strongKey, "", 900)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new JwtService(strongKey, "sheltertrust-test", 0))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new JwtService(strongKey, "sheltertrust-test", 86_401))
                .isInstanceOf(IllegalStateException.class);
    }
}
