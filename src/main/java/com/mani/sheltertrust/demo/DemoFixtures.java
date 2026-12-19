package com.mani.sheltertrust.demo;

import com.mani.sheltertrust.dto.request.CreateAppUserRequest;
import com.mani.sheltertrust.dto.request.ShelterInventoryRequest;
import com.mani.sheltertrust.dto.request.ShelterRequest;
import com.mani.sheltertrust.entities.AppUsers;
import com.mani.sheltertrust.enums.Role;
import com.mani.sheltertrust.exception.ResourceNotFoundException;
import com.mani.sheltertrust.location.GeoPoint;
import com.mani.sheltertrust.repositories.AppUsersRepository;
import com.mani.sheltertrust.service.AppUsersService;
import com.mani.sheltertrust.service.ShelterInventoryService;
import com.mani.sheltertrust.service.ShelterService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Stream;

@Component
class DemoFixtures {
    private static final List<DemoShelter> SHELTERS = List.of(
            new DemoShelter("a", "Shelter A", "DEMO_SHELTER_A_PASSWORD", 15, 5, true, false),
            new DemoShelter("b", "Shelter B", "DEMO_SHELTER_B_PASSWORD", 10, 30, true, true),
            new DemoShelter("c", "Shelter C", "DEMO_SHELTER_C_PASSWORD", 12, 12, false, true));

    private final AppUsersRepository users;
    private final AppUsersService accounts;
    private final ShelterService shelters;
    private final ShelterInventoryService inventory;

    DemoFixtures(AppUsersRepository users, AppUsersService accounts, ShelterService shelters,
                 ShelterInventoryService inventory) {
        this.users = users;
        this.accounts = accounts;
        this.shelters = shelters;
        this.inventory = inventory;
    }

    static Setup prepare(Function<String, String> setting, boolean located) {
        var outreach = new CreateAppUserRequest("Demo Outreach Worker", "outreach@demo.example.test",
                password(setting, "DEMO_OUTREACH_PASSWORD"), null, Role.OUTREACH_WORKER);
        List<Coordinator> coordinators = SHELTERS.stream().map(demo -> new Coordinator(demo,
                new CreateAppUserRequest(demo.name() + " Coordinator", "shelter-" + demo.code() + "@demo.example.test",
                        password(setting, demo.passwordVariable()), null, Role.COORDINATOR),
                demoLocation(demo, setting, located))).toList();
        return new Setup(outreach, coordinators);
    }

    Map<String, UUID> seed(Setup setup) {
        List<CreateAppUserRequest> requests = setup.accounts().toList();
        Map<String, UUID> ids = new LinkedHashMap<>();
        // Check existing roles before writing any missing accounts.
        for (CreateAppUserRequest request : requests) {
            AppUsers existing = users.findByNormalizedEmail(request.email()).orElse(null);
            if (existing != null) {
                if (existing.getRole() != request.role()) {
                    throw new IllegalStateException("An existing demo account has a different role");
                }
                ids.put(request.email(), existing.getId());
            }
        }
        Map<String, UUID> result = new LinkedHashMap<>();
        for (CreateAppUserRequest request : requests) {
            UUID id = ids.computeIfAbsent(request.email(), email -> accounts.createUser(request).id());
            result.put(request.email(), id);
        }
        for (Coordinator coordinator : setup.coordinators()) {
            createShelter(coordinator.demo(), result.get(coordinator.account().email()), coordinator.location());
        }
        return result;
    }

    private void createShelter(DemoShelter demo, UUID owner, ShelterRequest location) {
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

    private static ShelterRequest demoLocation(DemoShelter demo, Function<String, String> setting, boolean located) {
        if (!located) {
            return new ShelterRequest(demo.name(), demo.name(), true, demo.toilets(), demo.accessible());
        }
        String prefix = "DEMO_SHELTER_" + demo.code().toUpperCase(Locale.ROOT) + "_";
        String address = Objects.toString(setting.apply(prefix + "ADDRESS"), "").strip();
        try {
            GeoPoint point = new GeoPoint(Double.parseDouble(Objects.toString(setting.apply(prefix + "LATITUDE"), "")),
                    Double.parseDouble(Objects.toString(setting.apply(prefix + "LONGITUDE"), "")));
            if (address.isBlank() || address.length() > 255) {
                throw new IllegalArgumentException();
            }
            return new ShelterRequest("Fictional " + demo.name(), address, true, demo.toilets(), demo.accessible(),
                    point.latitude(), point.longitude());
        } catch (IllegalArgumentException malformed) {
            throw new IllegalStateException("Set verified " + prefix + "ADDRESS, LATITUDE and LONGITUDE for AWS demo mode");
        }
    }

    private static String password(Function<String, String> setting, String variable) {
        String value = setting.apply(variable);
        if (value == null || value.isBlank() || value.length() > 1024) {
            throw new IllegalStateException(variable + " must have a nonblank demo password");
        }
        return value;
    }

    record Setup(CreateAppUserRequest outreach, List<Coordinator> coordinators) {
        Stream<CreateAppUserRequest> accounts() {
            return Stream.concat(Stream.of(outreach), coordinators.stream().map(Coordinator::account));
        }
    }

    private record Coordinator(DemoShelter demo, CreateAppUserRequest account, ShelterRequest location) { }

    private record DemoShelter(String code, String name, String passwordVariable, int beds, int blankets,
                               boolean toilets, boolean accessible) { }
}
