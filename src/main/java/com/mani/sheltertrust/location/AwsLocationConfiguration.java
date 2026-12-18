package com.mani.sheltertrust.location;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.retries.StandardRetryStrategy;
import software.amazon.awssdk.services.geoplaces.GeoPlacesClient;
import software.amazon.awssdk.services.georoutes.GeoRoutesClient;

import java.time.Duration;
import java.util.Set;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "sheltertrust.location.provider", havingValue = "aws")
class AwsLocationConfiguration {
    // Places and Routes V2 data-plane regions from the Amazon Location endpoints reference.
    private static final Set<String> SUPPORTED_REGIONS = Set.of(
            "us-east-1", "us-east-2", "us-west-2", "ap-south-1", "ap-southeast-1", "ap-southeast-2",
            "ap-southeast-5", "ap-northeast-1", "ca-central-1", "eu-central-1", "eu-west-1",
            "eu-west-2", "eu-south-2", "eu-north-1", "sa-east-1", "us-gov-west-1");
    @Bean
    Region locationRegion(@Value("${sheltertrust.location.aws-region}") String region) {
        String value = region.trim();
        if (!SUPPORTED_REGIONS.contains(value)) {
            throw new IllegalStateException("Set AWS_REGION to a region supporting both Amazon Location Places and Routes");
        }
        return Region.of(value);
    }

    @Bean
    DefaultCredentialsProvider locationCredentials() {
        return DefaultCredentialsProvider.builder().build();
    }

    @Bean
    ClientOverrideConfiguration locationTimeouts(@Value("${sheltertrust.location.call-timeout-ms}") int total,
                                                 @Value("${sheltertrust.location.attempt-timeout-ms}") int attempt) {
        if (attempt < 1 || total < attempt || total > 30000) {
            throw new IllegalArgumentException("Location requires 0 < attempt timeout <= call timeout <= 30000 ms");
        }
        return ClientOverrideConfiguration.builder()
                .apiCallTimeout(Duration.ofMillis(total))
                .apiCallAttemptTimeout(Duration.ofMillis(attempt))
                .retryStrategy(StandardRetryStrategy.builder().maxAttempts(2).build())
                .build();
    }

    @Bean
    GeoPlacesClient locationPlaces(Region region, DefaultCredentialsProvider credentials,
                                   ClientOverrideConfiguration timeouts) {
        return GeoPlacesClient.builder().region(region).credentialsProvider(credentials)
                .httpClientBuilder(http(timeouts)).overrideConfiguration(timeouts).build();
    }

    @Bean
    GeoRoutesClient locationRoutes(Region region, DefaultCredentialsProvider credentials,
                                   ClientOverrideConfiguration timeouts) {
        return GeoRoutesClient.builder().region(region).credentialsProvider(credentials)
                .httpClientBuilder(http(timeouts)).overrideConfiguration(timeouts).build();
    }

    private static UrlConnectionHttpClient.Builder http(ClientOverrideConfiguration timeouts) {
        Duration attempt = timeouts.apiCallAttemptTimeout().orElseThrow();
        return UrlConnectionHttpClient.builder().connectionTimeout(attempt).socketTimeout(attempt);
    }
}
