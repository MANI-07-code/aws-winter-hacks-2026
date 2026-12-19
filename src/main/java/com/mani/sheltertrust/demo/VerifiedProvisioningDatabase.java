package com.mani.sheltertrust.demo;

import com.mani.sheltertrust.ShelterTrustApplication;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.Map;
import java.util.regex.Pattern;

final class VerifiedProvisioningDatabase {
    private static final Pattern VERIFIED_JDBC_URL = Pattern.compile(
            "jdbc:postgresql://[A-Za-z0-9.-]+(?::[0-9]{1,5})?/[A-Za-z0-9_-]+"
                    + "\\?sslmode=verify-full&sslrootcert=/[A-Za-z0-9._/-]+");

    private VerifiedProvisioningDatabase() { }

    static Map<String, Object> settings(Map<String, String> settings) {
        String url = required(settings, "DB_URL");
        if (!VERIFIED_JDBC_URL.matcher(url).matches()) {
            throw new IllegalStateException("DB_URL must specify one PostgreSQL host, sslmode=verify-full and an absolute sslrootcert path.");
        }
        return Map.of("DB_URL", url, "DB_USERNAME", required(settings, "DB_USERNAME"),
                "DB_PASSWORD", required(settings, "DB_PASSWORD"));
    }

    static String required(Map<String, String> settings, String key) {
        String value = settings.get(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Set " + key + " for provisioning.");
        }
        return value;
    }

    static ConfigurableApplicationContext open(Map<String, Object> database) {
        // The operator only supplies datasource settings to this non-web Spring context.
        StandardEnvironment environment = new StandardEnvironment();
        var sources = environment.getPropertySources();
        sources.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        sources.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        sources.addFirst(new MapPropertySource("provisioningDatabase", database));
        return new SpringApplicationBuilder(ShelterTrustApplication.class)
                .environment(environment).web(WebApplicationType.NONE).bannerMode(Banner.Mode.OFF)
                .logStartupInfo(false)
                .run("--spring.config.location=classpath:/application.properties", "--logging.level.root=OFF");
    }
}
