package com.mani.sheltertrust.demo;

import com.mani.sheltertrust.dto.request.CreateAppUserRequest;
import com.mani.sheltertrust.dto.request.ShelterInventoryRequest;
import com.mani.sheltertrust.dto.request.ShelterRequest;
import com.mani.sheltertrust.entities.AppUsers;
import com.mani.sheltertrust.enums.Role;
import com.mani.sheltertrust.exception.ResourceNotFoundException;
import com.mani.sheltertrust.location.GeoPoint;
import com.mani.sheltertrust.location.LocationMode;
import com.mani.sheltertrust.repositories.AppUsersRepository;
import com.mani.sheltertrust.service.AppUsersService;
import com.mani.sheltertrust.service.ShelterInventoryService;
import com.mani.sheltertrust.service.ShelterService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Component
@Profile("demo")
@ConditionalOnProperty(name = "sheltertrust.demo.enabled", havingValue = "true")
class DemoData implements ApplicationRunner {
    private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "[::1]", "::1");
    private static final List<DemoShelter> SHELTERS = List.of(
            new DemoShelter("a", "Shelter A", "DEMO_SHELTER_A_PASSWORD", 15, 5, true, false),
            new DemoShelter("b", "Shelter B", "DEMO_SHELTER_B_PASSWORD", 10, 30, true, true),
            new DemoShelter("c", "Shelter C", "DEMO_SHELTER_C_PASSWORD", 12, 12, false, true));

    private final Environment environment;
    private final AppUsersRepository users;
    private final AppUsersService accounts;
    private final ShelterService shelters;
    private final ShelterInventoryService inventory;
    private final LocationMode locationMode;

    DemoData(Environment environment, AppUsersRepository users, AppUsersService accounts, ShelterService shelters,
             ShelterInventoryService inventory, LocationMode locationMode) {
        this.environment = environment;
        this.users = users;
        this.accounts = accounts;
        this.shelters = shelters;
        this.inventory = inventory;
        this.locationMode = locationMode;
    }

    @Override
    public void run(ApplicationArguments args) {
        requireLocalDatabase();
        String outreach = password("DEMO_OUTREACH_PASSWORD");
        List<String> coordinatorPasswords = SHELTERS.stream().map(shelter -> password(shelter.passwordVariable())).toList();
        List<ShelterRequest> locations = SHELTERS.stream().map(this::demoLocation).toList();
        account("outreach@demo.example.test", "Demo Outreach Worker", Role.OUTREACH_WORKER, outreach);
        for (int i = 0; i < SHELTERS.size(); i++) {
            createShelter(SHELTERS.get(i), coordinatorPasswords.get(i), locations.get(i));
        }
    }

    private void createShelter(DemoShelter demo, String password, ShelterRequest location) {
        UUID owner = account("shelter-" + demo.code() + "@demo.example.test", demo.name() + " Coordinator",
                Role.COORDINATOR, password);
        UUID shelter;
        try {
            var existing = shelters.getMine(owner);
            if (!existing.name().equals(location.name()) || !existing.location().equals(location.location())
                    || !Objects.equals(existing.latitude(), location.latitude())
                    || !Objects.equals(existing.longitude(), location.longitude())) {
                throw new IllegalStateException("Demo coordinator is already assigned to a different shelter");
            }
            shelter = existing.id();
        } catch (ResourceNotFoundException missing) {
            shelter = shelters.registerShelter(owner, location).id();
        }
        try {
            inventory.getForCoordinator(shelter, owner);
        } catch (ResourceNotFoundException missing) {
            inventory.createInventory(shelter, owner, new ShelterInventoryRequest(demo.beds(), demo.blankets()));
        }
    }

    private ShelterRequest demoLocation(DemoShelter demo) {
        if (!locationMode.aws()) {
            return new ShelterRequest(demo.name(), demo.name(), true, demo.toilets(), demo.accessible());
        }
        String prefix = "DEMO_SHELTER_" + demo.code().toUpperCase(Locale.ROOT) + "_";
        String address = environment.getProperty(prefix + "ADDRESS", "").strip();
        try {
            GeoPoint point = new GeoPoint(Double.parseDouble(environment.getProperty(prefix + "LATITUDE", "")),
                    Double.parseDouble(environment.getProperty(prefix + "LONGITUDE", "")));
            if (address.isBlank() || address.length() > 255) {
                throw new IllegalArgumentException();
            }
            return new ShelterRequest("Fictional " + demo.name(), address, true, demo.toilets(), demo.accessible(),
                    point.latitude(), point.longitude());
        } catch (IllegalArgumentException malformed) {
            throw new IllegalStateException("Set verified " + prefix + "ADDRESS, LATITUDE and LONGITUDE for AWS demo mode");
        }
    }

    private UUID account(String email, String name, Role role, String password) {
        AppUsers existing = users.findByNormalizedEmail(email).orElse(null);
        if (existing == null) {
            return accounts.createUser(new CreateAppUserRequest(name, email, password, null, role)).id();
        }
        if (existing.getRole() != role) {
            throw new IllegalStateException("An existing demo account has a different role");
        }
        return existing.getId();
    }

    private String password(String variable) {
        String value = environment.getProperty(variable);
        if (value == null || value.isBlank() || value.length() > 1024) {
            throw new IllegalStateException(variable + " must have a nonblank demo password");
        }
        return value;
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

    private record DemoShelter(String code, String name, String passwordVariable, int beds, int blankets,
                               boolean toilets, boolean accessible) {
    }
}
