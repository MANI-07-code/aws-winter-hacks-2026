package com.mani.sheltertrust.notification;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Configuration(proxyBeanMethods = false)
class NotificationConfiguration {
    NotificationConfiguration(@Value("${sheltertrust.notifications.provider:mock}") String provider,
                              Environment environment) {
        if (!provider.equalsIgnoreCase("mock") && !provider.equalsIgnoreCase("sns")) {
            throw new IllegalStateException("NOTIFICATION_PROVIDER must be mock or sns");
        }
        if (environment.acceptsProfiles(Profiles.of("prod", "production")) && !provider.equalsIgnoreCase("sns")) {
            throw new IllegalStateException("Production requires NOTIFICATION_PROVIDER=sns");
        }
    }

    @Bean(destroyMethod = "shutdown", defaultCandidate = false)
    ThreadPoolExecutor notificationExecutor() {
        return new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(32),
                Thread.ofPlatform().daemon().name("sheltertrust-notifications-", 0).factory());
    }
}
