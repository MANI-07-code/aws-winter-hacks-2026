package com.mani.sheltertrust.demo;

import com.mani.sheltertrust.location.LocationMode;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.Set;

@Component
@Profile("demo")
@ConditionalOnProperty(name = "sheltertrust.demo.enabled", havingValue = "true")
class DemoData implements ApplicationRunner {
    private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "[::1]", "::1");

    private final Environment environment;
    private final DemoFixtures fixtures;
    private final LocationMode locationMode;

    DemoData(Environment environment, DemoFixtures fixtures, LocationMode locationMode) {
        this.environment = environment;
        this.fixtures = fixtures;
        this.locationMode = locationMode;
    }

    @Override
    public void run(ApplicationArguments args) {
        requireLocalDatabase();
        fixtures.seed(DemoFixtures.prepare(environment::getProperty, locationMode.aws()));
    }

    private void requireLocalDatabase() {
        String url = environment.getProperty("spring.datasource.url", "");
        if (environment.acceptsProfiles(Profiles.of("prod", "production")) || !url.startsWith("jdbc:postgresql://")) {
            throw new IllegalStateException("Demo seeding requires a non-production profile and loopback PostgreSQL");
        }
        URI uri;
        try {
            uri = URI.create(url.substring("jdbc:".length()));
        } catch (IllegalArgumentException invalid) {
            throw new IllegalStateException("Demo seeding requires a loopback PostgreSQL URL");
        }
        if (uri.getHost() == null || !LOCAL_HOSTS.contains(uri.getHost())) {
            throw new IllegalStateException("Demo seeding requires a loopback PostgreSQL URL");
        }
    }
}
