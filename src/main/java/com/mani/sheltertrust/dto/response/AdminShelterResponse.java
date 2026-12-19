package com.mani.sheltertrust.dto.response;

import java.util.UUID;

public record AdminShelterResponse(UUID id, String name, String location, boolean hasWater, boolean hasToilets,
                                   boolean wheelchairAccessible, String coordinatorName, boolean inventoryInitialized) { }
