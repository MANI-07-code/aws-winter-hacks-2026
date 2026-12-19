package com.mani.sheltertrust.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.UUID;

@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class JwtService {
    private static final String CREDENTIAL_VERSION = "cv";

    private final String issuer;
    private final Duration lifetime;
    private final JwtEncoder encoder;
    private final NimbusJwtDecoder decoder;

    public JwtService(@Value("${sheltertrust.security.jwt-secret}") String encodedSecret,
                      @Value("${sheltertrust.security.jwt-issuer}") String issuer,
                      @Value("${sheltertrust.security.jwt-ttl-seconds}") long seconds) {
        if (issuer.isBlank() || seconds < 1 || seconds > 86_400) {
            throw new IllegalStateException("JWT issuer must be set and token lifetime must be 1–86400 seconds");
        }
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(encodedSecret);
        } catch (IllegalArgumentException badEncoding) {
            throw new IllegalStateException("JWT_SIGNING_SECRET must be valid Base64");
        }
        if (keyBytes.length < 32) {
            throw new IllegalStateException("JWT_SIGNING_SECRET must contain at least 32 random bytes encoded as Base64");
        }

        this.issuer = issuer;
        this.lifetime = Duration.ofSeconds(seconds);
        SecretKey key = new SecretKeySpec(keyBytes, "HmacSHA256");
        encoder = NimbusJwtEncoder.withSecretKey(key).algorithm(MacAlgorithm.HS256).build();
        decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(new JwtIssuerValidator(issuer),
                new JwtTimestampValidator(Duration.ZERO), JwtService::validateClaims));
    }

    public Jwt issue(UUID userId, long credentialVersion) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        JwtClaimsSet claims = JwtClaimsSet.builder().subject(userId.toString()).issuer(issuer)
                .issuedAt(now).expiresAt(now.plus(lifetime))
                .claim(CREDENTIAL_VERSION, Long.toString(credentialVersion)).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims));
    }

    public static long credentialVersion(Jwt token) {
        Object claim = token.getClaims().getOrDefault(CREDENTIAL_VERSION, "0");
        if (claim instanceof String value && value.matches("0|[1-9][0-9]{0,18}")) {
            try {
                return Long.parseLong(value);
            } catch (NumberFormatException ignored) {
                // Values beyond the database range are invalid.
            }
        }
        throw new InvalidBearerTokenException("Invalid credential version");
    }

    JwtDecoder decoder() {
        return decoder;
    }

    private static OAuth2TokenValidatorResult validateClaims(Jwt token) {
        String subject = token.getSubject();
        Instant issued = token.getIssuedAt();
        Instant expires = token.getExpiresAt();
        if (subject != null && issued != null && expires != null && !issued.isAfter(Instant.now())
                && expires.isAfter(issued)) {
            try {
                if (UUID.fromString(subject).toString().equals(subject)) {
                    return OAuth2TokenValidatorResult.success();
                }
            } catch (IllegalArgumentException ignored) {
                // A malformed subject is handled like any other invalid token.
            }
        }
        return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
    }
}
