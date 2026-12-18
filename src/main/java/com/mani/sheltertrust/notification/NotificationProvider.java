package com.mani.sheltertrust.notification;

public interface NotificationProvider {
    Outcome send(NotificationMessage message);

    enum Outcome { SIMULATED, PUBLISHED, UNMAPPED }
}
