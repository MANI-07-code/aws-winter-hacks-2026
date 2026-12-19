package com.mani.sheltertrust.demo;

import com.mani.sheltertrust.ShelterTrustApplication;
import com.mani.sheltertrust.dto.request.CreateAppUserRequest;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.io.PrintStream;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/** A one-time operator entry point. It is dispatched only by the executable's main method. */
public final class DemoProvisioningCommand {
    private static final Pattern VERIFIED_JDBC_URL = Pattern.compile(
            "jdbc:postgresql://[A-Za-z0-9.-]+(?::[0-9]{1,5})?/[A-Za-z0-9_-]+"
                    + "\\?sslmode=verify-full&sslrootcert=/[A-Za-z0-9._/-]+");

    private DemoProvisioningCommand() { }

    public static int run(String[] args, Map<String, String> settings, PrintStream output, PrintStream error) {
        if (args.length != 1 || !"true".equals(settings.get("SHELTERTRUST_PROVISION_DEMO"))) {
            error.println("Demo provisioning requires only the provision-demo command and SHELTERTRUST_PROVISION_DEMO=true.");
            return 2;
        }

        DemoFixtures.Setup setup;
        Map<String, Object> database;
        try {
            String url = required(settings, "DB_URL");
            if (!VERIFIED_JDBC_URL.matcher(url).matches()) {
                throw new IllegalStateException("DB_URL must specify one PostgreSQL host, sslmode=verify-full and an absolute sslrootcert path.");
            }
            database = Map.of("DB_URL", url, "DB_USERNAME", required(settings, "DB_USERNAME"),
                    "DB_PASSWORD", required(settings, "DB_PASSWORD"));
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

        // Use only the explicitly accepted datasource settings. Ambient Spring profiles,
        // driver overrides and external configuration cannot change this one-time context.
        StandardEnvironment environment = new StandardEnvironment();
        var sources = environment.getPropertySources();
        sources.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        sources.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        sources.addFirst(new MapPropertySource("provisioningDatabase", database));

        Map<String, UUID> identities;
        try (var context = new SpringApplicationBuilder(ShelterTrustApplication.class)
                .environment(environment).web(WebApplicationType.NONE).bannerMode(Banner.Mode.OFF)
                .logStartupInfo(false)
                .run("--spring.config.location=classpath:/application.properties", "--logging.level.root=OFF")) {
            identities = context.getBean(DemoFixtures.class).seed(setup);
        } catch (RuntimeException failure) {
            error.println("Demo provisioning failed. Check verified database access, migrations and existing demo roles and shelters.");
            return 1;
        }
        identities.forEach((email, id) -> output.println(id + " " + email));
        return 0;
    }

    private static String required(Map<String, String> settings, String key) {
        String value = settings.get(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Set " + key + " for demo provisioning.");
        }
        return value;
    }
}
