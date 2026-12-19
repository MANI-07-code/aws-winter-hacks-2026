package com.mani.sheltertrust.demo;

import com.mani.sheltertrust.location.LocationMode;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class DemoProvisioningCommandTests {
    @Test
    void requiresExactCommandAndExplicitOptInBeforeBootstrapping() {
        assertRefused(new String[]{"provision-demo"}, Map.of(), "SHELTERTRUST_PROVISION_DEMO=true");
        assertRefused(new String[]{"provision-demo", "--server.port=8080"}, settings(), "only the provision-demo command");
    }

    @Test
    void rejectsUnverifiedOrOverriddenTlsAndKeepsUrlOutOfOutput() {
        for (String query : new String[]{"sslmode=require&sslrootcert=/run/rds/ca.pem",
                "sslmode=verify-full&sslrootcert=/run/rds/ca.pem&sslfactory=other",
                "sslmode=verify-full&sslrootcert=relative.pem"}) {
            var settings = settings();
            settings.put("DB_URL", "jdbc:postgresql://private.example.test:5432/sheltertrust?" + query);
            assertRefused(new String[]{"provision-demo"}, settings, "sslmode=verify-full");
        }
    }

    @Test
    void checksUniquePasswordsAndVerifiedLocationsBeforeConnecting() {
        var repeated = settings();
        repeated.put("DEMO_SHELTER_C_PASSWORD", repeated.get("DEMO_SHELTER_A_PASSWORD"));
        assertRefused(new String[]{"provision-demo"}, repeated, "four distinct demo passwords");

        var missingLocation = settings();
        missingLocation.remove("DEMO_SHELTER_C_LATITUDE");
        assertRefused(new String[]{"provision-demo"}, missingLocation, "DEMO_SHELTER_C_ADDRESS");
    }

    @Test
    void localDemoStillRejectsRemotePostgresAndProduction() {
        DemoFixtures fixtures = mock(DemoFixtures.class);
        var environment = new MockEnvironment().withProperty("spring.datasource.url",
                "jdbc:postgresql://private.example.test:5432/sheltertrust?sslmode=verify-full");
        var local = new DemoData(environment, fixtures, new LocationMode("simulated"));
        assertThatThrownBy(() -> local.run(null)).hasMessageContaining("loopback PostgreSQL");
        environment.setProperty("spring.datasource.url", "jdbc:postgresql://127.0.0.1:5432/sheltertrust");
        environment.setActiveProfiles("demo", "prod");
        assertThatThrownBy(() -> local.run(null)).hasMessageContaining("non-production");
        verifyNoInteractions(fixtures);
    }

    private static Map<String, String> settings() {
        Map<String, String> settings = new HashMap<>(Map.of(
                "SHELTERTRUST_PROVISION_DEMO", "true",
                "DB_URL", "jdbc:postgresql://private.example.test:5432/sheltertrust?sslmode=verify-full&sslrootcert=/run/rds/ca.pem",
                "DB_USERNAME", "fixture_user",
                "DB_PASSWORD", "fixture_database_password",
                "DEMO_OUTREACH_PASSWORD", "fixture_outreach_password",
                "DEMO_SHELTER_A_PASSWORD", "fixture_shelter_a_password",
                "DEMO_SHELTER_B_PASSWORD", "fixture_shelter_b_password",
                "DEMO_SHELTER_C_PASSWORD", "fixture_shelter_c_password"));
        for (String shelter : new String[]{"A", "B", "C"}) {
            settings.put("DEMO_SHELTER_" + shelter + "_ADDRESS", "Fixture public address");
            settings.put("DEMO_SHELTER_" + shelter + "_LATITUDE", "-33.8");
            settings.put("DEMO_SHELTER_" + shelter + "_LONGITUDE", "151.2");
        }
        return settings;
    }

    private static void assertRefused(String[] args, Map<String, String> settings, String reason) {
        var output = new ByteArrayOutputStream();
        var error = new ByteArrayOutputStream();
        assertThat(DemoProvisioningCommand.run(args, settings, new PrintStream(output), new PrintStream(error)))
                .isEqualTo(2);
        assertThat(output.toString(StandardCharsets.UTF_8)).isEmpty();
        String diagnostic = error.toString(StandardCharsets.UTF_8);
        assertThat(diagnostic).contains(reason).doesNotContain("jdbc:postgresql://", "fixture_");
    }
}
