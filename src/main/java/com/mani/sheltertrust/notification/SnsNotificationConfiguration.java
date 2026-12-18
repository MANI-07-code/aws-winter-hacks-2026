package com.mani.sheltertrust.notification;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.retries.StandardRetryStrategy;
import software.amazon.awssdk.services.sns.SnsClient;

import java.time.Duration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "sheltertrust.notifications.provider", havingValue = "sns")
class SnsNotificationConfiguration {
    static Region requireRegion(String region) {
        String value = region.strip();
        if (!value.matches("[a-z]{2}(?:-[a-z0-9]+)+-[0-9]+") || !Region.regions().contains(Region.of(value))) {
            throw new IllegalStateException("Set SNS_REGION or AWS_REGION to a valid AWS region");
        }
        return Region.of(value);
    }

    @Bean
    SnsClient notificationSnsClient(@Value("${sheltertrust.notifications.sns-region}") String region) {
        Duration attempt = Duration.ofSeconds(2);
        // The SDK's default credentials provider chain resolves the deployment identity.
        return SnsClient.builder().region(requireRegion(region))
                .httpClientBuilder(UrlConnectionHttpClient.builder().connectionTimeout(attempt).socketTimeout(attempt))
                .overrideConfiguration(ClientOverrideConfiguration.builder().apiCallTimeout(Duration.ofSeconds(5))
                        .apiCallAttemptTimeout(attempt)
                        .retryStrategy(StandardRetryStrategy.builder().maxAttempts(2).build()).build())
                .build();
    }
}
