package com.mani.sheltertrust.extraction;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.retries.StandardRetryStrategy;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;

import java.time.Duration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "sheltertrust.ai.provider", havingValue = "bedrock")
class BedrockConfiguration {
    @Bean
    BedrockRuntimeClient bedrockClient(@Value("${sheltertrust.ai.bedrock-region}") String region,
                                       @Value("${sheltertrust.ai.call-timeout-ms}") int total,
                                       @Value("${sheltertrust.ai.attempt-timeout-ms}") int attempt) {
        String regionId = region.strip();
        if (!regionId.matches("[a-z]{2}(-[a-z0-9]+)+-[0-9]+")) {
            throw new IllegalStateException("Set BEDROCK_REGION or AWS_REGION to your Bedrock Runtime region");
        }
        if (attempt < 1 || total < attempt || total > 120000) {
            throw new IllegalStateException("Bedrock requires 0 < attempt timeout <= call timeout <= 120000 ms");
        }

        Duration attemptTimeout = Duration.ofMillis(attempt);
        // The SDK uses its default credentials provider chain when no override is supplied.
        return BedrockRuntimeClient.builder().region(Region.of(regionId))
                .overrideConfiguration(ClientOverrideConfiguration.builder()
                        .apiCallTimeout(Duration.ofMillis(total)).apiCallAttemptTimeout(attemptTimeout)
                        .retryStrategy(StandardRetryStrategy.builder().maxAttempts(2).build()).build())
                .httpClientBuilder(UrlConnectionHttpClient.builder()
                        .connectionTimeout(Duration.ofMillis(Math.min(attempt, 3000))).socketTimeout(attemptTimeout))
                .build();
    }
}
