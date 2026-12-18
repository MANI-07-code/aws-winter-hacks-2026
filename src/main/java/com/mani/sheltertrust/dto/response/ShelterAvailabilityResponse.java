package com.mani.sheltertrust.dto.response;

import java.util.UUID;

public record ShelterAvailabilityResponse(UUID shelterId, String name, String location, boolean wheelchairAccessible,
                                           int availableBeds, int availableBlankets, int usableCapacity,
                                           Double latitude, Double longitude) {
}
