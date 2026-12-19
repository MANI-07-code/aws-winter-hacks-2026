package com.mani.sheltertrust.service;

import com.mani.sheltertrust.dto.request.CreateAppUserRequest;
import com.mani.sheltertrust.dto.response.AppUserResponse;
import com.mani.sheltertrust.entities.AppUsers;
import com.mani.sheltertrust.enums.Role;
import com.mani.sheltertrust.exception.InvalidBusinessOperationException;
import com.mani.sheltertrust.exception.DuplicateResourceException;
import com.mani.sheltertrust.exception.ResourceNotFoundException;
import com.mani.sheltertrust.repositories.AppUsersRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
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
    private final PasswordEncoder passwordEncoder;

    public AppUsersService(AppUsersRepository users, PasswordEncoder passwordEncoder) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public @Valid AppUserResponse createUser(@NotNull @Valid CreateAppUserRequest request) {
        return createUser(request, false);
    }

    @Transactional
    public @Valid AppUserResponse registerUser(@NotNull @Valid CreateAppUserRequest request) {
        if (request.role() != Role.COORDINATOR && request.role() != Role.OUTREACH_WORKER) {
            throw new InvalidBusinessOperationException("Only outreach workers and coordinators can be registered");
        }
        requireInitialPassword(request);
        return createUser(request, true);
    }

    @Transactional
    public @Valid AppUserResponse provisionInitialAdmin(@NotNull @Valid CreateAppUserRequest request) {
        if (request.role() != Role.ADMIN) {
            throw new InvalidBusinessOperationException("Initial administrator provisioning requires the ADMIN role");
        }
        requireInitialPassword(request);
        users.lockInitialAdminProvisioning();
        var existing = users.findFirstByRole(Role.ADMIN);
        if (existing.isPresent()) {
            if (!existing.get().getEmail().equals(request.email())) {
                throw new DuplicateResourceException("An initial administrator already exists");
            }
            return AppUserResponse.from(existing.get());
        }
        return createUser(request, true);
    }

    private static void requireInitialPassword(CreateAppUserRequest request) {
        if (request.password() == null || request.password().length() < 15) {
            throw new InvalidBusinessOperationException("Initial password must be at least 15 characters");
        }
    }

    private AppUserResponse createUser(CreateAppUserRequest request, boolean passwordChangeRequired) {
        if (users.existsByNormalizedEmail(request.email())) {
            throw new DuplicateResourceException(DUPLICATE_EMAIL);
        }

        AppUsers user = new AppUsers();
        user.setDisplayName(request.displayName());
        user.setEmail(request.email());
        user.setPhoneNumber(request.phoneNumber());
        user.setRole(request.role());
        user.setPasswordChangeRequired(passwordChangeRequired);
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
