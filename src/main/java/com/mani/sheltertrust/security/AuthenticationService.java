package com.mani.sheltertrust.security;

import com.mani.sheltertrust.dto.request.LoginRequest;
import com.mani.sheltertrust.dto.response.LoginResponse;
import com.mani.sheltertrust.entities.AppUsers;
import com.mani.sheltertrust.repositories.AppUsersRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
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

        var token = tokens.issue(user.getId());
        return new LoginResponse(token.getTokenValue(), "Bearer", token.getExpiresAt(),
                user.getId(), user.getDisplayName(), user.getRole());
    }
}
