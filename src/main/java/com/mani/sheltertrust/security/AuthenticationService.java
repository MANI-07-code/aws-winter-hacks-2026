package com.mani.sheltertrust.security;

import com.mani.sheltertrust.dto.request.ChangePasswordRequest;
import com.mani.sheltertrust.dto.request.LoginRequest;
import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import com.mani.sheltertrust.dto.response.LoginResponse;
import com.mani.sheltertrust.entities.AppUsers;
import com.mani.sheltertrust.repositories.AppUsersRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
@Validated
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class AuthenticationService {
    private static final Pattern HASH = Pattern.compile("[0-9a-fA-F]{96}");

    private final AppUsersRepository users;
    private final PasswordEncoder passwords;
    private final JwtService tokens;
    private final String dummyHash;

    public AuthenticationService(AppUsersRepository users, PasswordEncoder passwords, JwtService tokens) {
        this.users = users;
        this.passwords = passwords;
        this.tokens = tokens;
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    @Transactional(readOnly = true)
    public LoginResponse login(LoginRequest request) {
        AppUsers user = users.findByNormalizedEmail(request.email().toLowerCase(Locale.ROOT)).orElse(null);
        String hash = user == null ? null : user.getPasswordHash();
        boolean usableHash = hash != null && HASH.matcher(hash).matches();
        boolean matches = passwords.matches(request.password(), usableHash ? hash : dummyHash);
        if (!usableHash || !matches) {
            throw new BadCredentialsException("Invalid email or password");
        }

        var token = tokens.issue(user.getId(), user.getCredentialVersion());
        return new LoginResponse(token.getTokenValue(), "Bearer", token.getExpiresAt(),
                user.getId(), user.getDisplayName(), user.getRole(), user.isPasswordChangeRequired());
    }

    @Transactional
    public void changePassword(UUID userId, long tokenVersion, @Valid ChangePasswordRequest request) {
        AppUsers user = users.findById(userId).orElse(null);
        if (user == null || user.getCredentialVersion() != tokenVersion) {
            throw new InvalidBearerTokenException("Credentials have changed");
        }
        String hash = user.getPasswordHash();
        if (hash == null || !HASH.matcher(hash).matches() || !passwords.matches(request.currentPassword(), hash)) {
            throw new IncorrectCurrentPassword();
        }
        if (users.changePassword(userId, tokenVersion, passwords.encode(request.newPassword())) != 1) {
            throw new InvalidBearerTokenException("Credentials have changed");
        }
    }

    public static final class IncorrectCurrentPassword extends BadCredentialsException {
        IncorrectCurrentPassword() {
            super("Current password is incorrect");
        }
    }
}
