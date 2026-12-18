package com.mani.sheltertrust.notification;

import com.mani.sheltertrust.enums.Role;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

public record NotificationMessage(UUID recipientId, Role role, List<Item> events) {
    public NotificationMessage {
        events = List.copyOf(events);
    }

    public String subject() {
        return "ShelterTrust — " + (events.size() > 1 ? "Workflow update" : events.getFirst().subject());
    }

    public String body() {
        return events.stream().map(item -> item.text() + "\nReference: " + item.reference())
                .collect(Collectors.joining("\n\n"));
    }

    public record Item(NotificationEventType type, UUID reference, String subject, String text) {}
}
