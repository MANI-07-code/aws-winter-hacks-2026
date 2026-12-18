package com.mani.sheltertrust.notification;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "sheltertrust.notifications.provider", havingValue = "mock", matchIfMissing = true)
final class MockNotificationProvider implements NotificationProvider {
    @Override
    public Outcome send(NotificationMessage message) {
        return Outcome.SIMULATED;
    }
}
