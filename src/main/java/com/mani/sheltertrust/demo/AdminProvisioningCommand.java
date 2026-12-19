package com.mani.sheltertrust.demo;

import com.mani.sheltertrust.dto.request.CreateAppUserRequest;
import com.mani.sheltertrust.dto.response.AppUserResponse;
import com.mani.sheltertrust.enums.Role;
import com.mani.sheltertrust.exception.DuplicateResourceException;
import com.mani.sheltertrust.service.AppUsersService;
import jakarta.validation.Validator;

import java.io.PrintStream;
import java.util.Map;

public final class AdminProvisioningCommand {
    private AdminProvisioningCommand() { }

    public static int run(String[] args, Map<String, String> settings, PrintStream output, PrintStream error) {
        if (args.length != 1 || !"true".equals(settings.get("SHELTERTRUST_PROVISION_ADMIN"))) {
            error.println("Admin provisioning requires only the provision-admin command and SHELTERTRUST_PROVISION_ADMIN=true.");
            return 2;
        }

        Map<String, Object> database;
        CreateAppUserRequest request;
        try {
            database = VerifiedProvisioningDatabase.settings(settings);
            String password = VerifiedProvisioningDatabase.required(settings, "ADMIN_INITIAL_PASSWORD");
            if (password.length() < 15 || password.length() > 1024) {
                throw new IllegalStateException("ADMIN_INITIAL_PASSWORD must have 15–1024 characters.");
            }
            request = new CreateAppUserRequest(
                    VerifiedProvisioningDatabase.required(settings, "ADMIN_FULL_NAME").strip(),
                    VerifiedProvisioningDatabase.required(settings, "ADMIN_EMAIL").strip(),
                    password, null, Role.ADMIN);
        } catch (IllegalStateException invalid) {
            error.println(invalid.getMessage());
            return 2;
        }

        AppUserResponse admin;
        try (var context = VerifiedProvisioningDatabase.open(database)) {
            if (!context.getBean(Validator.class).validate(request).isEmpty()) {
                error.println("Admin provisioning requires a valid full name and email.");
                return 2;
            }
            admin = context.getBean(AppUsersService.class).provisionInitialAdmin(request);
        } catch (DuplicateResourceException conflict) {
            error.println("Admin provisioning refused: an administrator already exists or the email is in use.");
            return 1;
        } catch (RuntimeException failure) {
            error.println("Admin provisioning failed. Check verified database access and migrations.");
            return 1;
        }
        output.println(admin.id() + " " + admin.email());
        return 0;
    }
}
