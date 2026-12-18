package com.mani.sheltertrust;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.security.SecureRandom;
import java.util.Base64;

@SpringBootTest
class ShelterTrustApplicationTests {

    @DynamicPropertySource
    static void jwtSettings(DynamicPropertyRegistry registry) {
        byte[] secret = new byte[32];
        new SecureRandom().nextBytes(secret);
        registry.add("sheltertrust.security.jwt-secret", () -> Base64.getEncoder().encodeToString(secret));
    }

    @Test
    void contextLoads() {
    }

}
