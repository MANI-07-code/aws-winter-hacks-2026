package com.mani.sheltertrust.extraction;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

@Configuration(proxyBeanMethods = false)
class ExtractionConfiguration {
    ExtractionConfiguration(@Value("${sheltertrust.ai.provider:mock}") String provider, Environment environment) {
        if (!provider.equalsIgnoreCase("mock") && !provider.equalsIgnoreCase("bedrock")) {
            throw new IllegalStateException("AI_PROVIDER must be mock or bedrock");
        }
        if (environment.acceptsProfiles(Profiles.of("prod", "production")) && !provider.equalsIgnoreCase("bedrock")) {
            throw new IllegalStateException("Production requires AI_PROVIDER=bedrock");
        }
    }
}
