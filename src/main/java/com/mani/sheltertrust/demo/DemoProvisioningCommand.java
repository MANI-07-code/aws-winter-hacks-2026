package com.mani.sheltertrust.demo;

import com.mani.sheltertrust.dto.request.CreateAppUserRequest;

import java.io.PrintStream;
import java.util.Map;
import java.util.UUID;

/** A one-time operator entry point. It is dispatched only by the executable's main method. */
public final class DemoProvisioningCommand {
    private DemoProvisioningCommand() { }

    public static int run(String[] args, Map<String, String> settings, PrintStream output, PrintStream error) {
        if (args.length != 1 || !"true".equals(settings.get("SHELTERTRUST_PROVISION_DEMO"))) {
            error.println("Demo provisioning requires only the provision-demo command and SHELTERTRUST_PROVISION_DEMO=true.");
            return 2;
        }

        DemoFixtures.Setup setup;
        Map<String, Object> database;
        try {
            database = VerifiedProvisioningDatabase.settings(settings);
            setup = DemoFixtures.prepare(settings::get, true);
            var passwords = setup.accounts().map(CreateAppUserRequest::password).toList();
            if (passwords.stream().anyMatch(password -> password.length() < 16)
                    || passwords.stream().distinct().count() != passwords.size()) {
                throw new IllegalStateException("Supply four distinct demo passwords of at least 16 characters.");
            }
        } catch (IllegalStateException invalid) {
            error.println(invalid.getMessage());
            return 2;
        }

        Map<String, UUID> identities;
        try (var context = VerifiedProvisioningDatabase.open(database)) {
            identities = context.getBean(DemoFixtures.class).seed(setup);
        } catch (RuntimeException failure) {
            error.println("Demo provisioning failed. Check verified database access, migrations and existing demo roles and shelters.");
            return 1;
        }
        identities.forEach((email, id) -> output.println(id + " " + email));
        return 0;
    }
}
