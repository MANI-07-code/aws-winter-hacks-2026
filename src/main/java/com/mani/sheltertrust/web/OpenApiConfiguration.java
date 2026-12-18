package com.mani.sheltertrust.web;

import com.mani.sheltertrust.dto.response.ApiError;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "springdoc.api-docs.enabled", havingValue = "true")
@OpenAPIDefinition(info = @Info(title = "ShelterTrust API", version = "1"))
@SecurityScheme(name = "bearerAuth", type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
class OpenApiConfiguration {
    @Bean
    OpenApiCustomizer apiErrors() {
        return api -> {
            if (api.getComponents() == null) {
                api.setComponents(new io.swagger.v3.oas.models.Components());
            }
            var schemas = io.swagger.v3.core.converter.ModelConverters.getInstance().readAll(ApiError.class);
            schemas.forEach(api.getComponents()::addSchemas);
            api.getPaths().forEach((path, item) -> item.readOperations().forEach(operation -> {
                addError(operation.getResponses(), "400", "Invalid request");
                addError(operation.getResponses(), "401", "Authentication failed or Bearer token missing or invalid");
                if ("/api/auth/login".equals(path)) {
                    addError(operation.getResponses(), "429", "Login attempt limit reached");
                } else {
                    addError(operation.getResponses(), "403", "Role or ownership check failed");
                    addError(operation.getResponses(), "404", "Resource not found within the caller's scope");
                    addError(operation.getResponses(), "409", "The operation conflicts with current state");
                    addError(operation.getResponses(), "503", "Authentication or a required service is temporarily unavailable");
                }
                if ("/api/assistance-requests/extract".equals(path)) {
                    addError(operation.getResponses(), "422", "Use a direct description of assistance needs");
                    addError(operation.getResponses(), "429", "Extraction limit reached or provider throttled");
                    addError(operation.getResponses(), "502", "Provider returned an invalid draft");
                    addError(operation.getResponses(), "504", "Extraction timed out");
                }
                addError(operation.getResponses(), "500", "Unexpected server error");
                addRequestExample(path, operation);
            }));
        };
    }

    private static void addRequestExample(String path, io.swagger.v3.oas.models.Operation operation) {
        if (operation.getRequestBody() == null || operation.getRequestBody().getContent() == null) {
            return;
        }
        Map<String, Object> example = switch (path) {
            case "/api/auth/login" -> Map.of("email", "outreach@demo.example.test", "password", "<provisioned password>");
            case "/api/shelters", "/api/shelters/{id}" -> Map.of("name", "Shelter A", "location", "Shelter A",
                    "hasWater", true, "hasToilets", true, "wheelchairAccessible", false);
            case "/api/shelters/{shelterId}/inventory" -> Map.of("beds", 15, "blankets", 5);
            case "/api/assistance-requests/extract" -> Map.of("description",
                    "I found 25 homeless people near New Delhi Railway Station, including 5 elderly people and 2 wheelchair users.");
            case "/api/assistance-requests" -> Map.of("location", "Winter outreach site", "totalPeople", 25,
                    "elderlyCount", 5, "wheelchairUsers", 2);
            case "/api/resource-transfers/{transferId}/accept-outgoing" -> Map.of("transportationAvailable", true);
            default -> Map.of();
        };
        if (!example.isEmpty()) {
            operation.getRequestBody().getContent().values().forEach(media -> media.setExample(example));
        }
    }

    private static void addError(io.swagger.v3.oas.models.responses.ApiResponses responses, String code,
                                 String description) {
        var content = new Content().addMediaType("application/json",
                new MediaType().schema(new Schema<>().$ref("#/components/schemas/ApiError")));
        responses.putIfAbsent(code, new ApiResponse().description(description).content(content));
    }
}
