package com.mani.sheltertrust.service;

import com.mani.sheltertrust.dto.request.CreateAppUserRequest;
import com.mani.sheltertrust.dto.response.AppUserResponse;
import com.mani.sheltertrust.entities.AppUsers;
import com.mani.sheltertrust.exception.DuplicateResourceException;
import com.mani.sheltertrust.exception.ResourceNotFoundException;
import com.mani.sheltertrust.repositories.AppUsersRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.util.List;
import java.util.UUID;

@Service
@Validated
@Transactional(readOnly = true)
public class AppUsersService {
    private static final String DUPLICATE_EMAIL = "Email address is already registered";

    private final AppUsersRepository users;
    private final PasswordEncoder passwordEncoder = Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();

    public AppUsersService(AppUsersRepository users) {
        this.users = users;
    }

    @Transactional
    public @Valid AppUserResponse createUser(@NotNull @Valid CreateAppUserRequest request) {
        if (users.existsByNormalizedEmail(request.email())) {
            throw new DuplicateResourceException(DUPLICATE_EMAIL);
        }

        AppUsers user = new AppUsers();
        user.setDisplayName(request.displayName());
        user.setEmail(request.email());
        user.setPhoneNumber(request.phoneNumber());
        user.setRole(request.role());
        if (request.password() != null) {
            user.setPasswordHash(passwordEncoder.encode(request.password()));
        }

        try {
            return AppUserResponse.from(users.saveAndFlush(user));
        } catch (DataIntegrityViolationException failure) {
            throw DuplicateResourceException.translate(failure, DUPLICATE_EMAIL,
                    "uq_app_user_email", "uq_app_user_email_case_insensitive");
        }
    }

    public @Valid AppUserResponse getUserById(@NotNull UUID userId) {
        return AppUserResponse.from(findUser(userId));
    }

    public List<@Valid AppUserResponse> listUsers() {
        return users.findAll().stream().map(AppUserResponse::from).toList();
    }

    AppUsers findUser(UUID userId) {
        return users.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + userId));
    }
}
