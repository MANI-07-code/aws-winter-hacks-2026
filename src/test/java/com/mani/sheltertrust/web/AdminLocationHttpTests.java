package com.mani.sheltertrust.web;

import com.mani.sheltertrust.dto.request.CreateAppUserRequest;
import com.mani.sheltertrust.enums.Role;
import com.mani.sheltertrust.security.JwtService;
import com.mani.sheltertrust.service.AppUsersService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import software.amazon.awssdk.services.geoplaces.GeoPlacesClient;
import software.amazon.awssdk.services.geoplaces.model.Address;
import software.amazon.awssdk.services.geoplaces.model.GeocodeRequest;
import software.amazon.awssdk.services.geoplaces.model.GeocodeResponse;
import software.amazon.awssdk.services.geoplaces.model.GeocodeResultItem;
import software.amazon.awssdk.services.geoplaces.model.ReverseGeocodeRequest;
import software.amazon.awssdk.services.geoplaces.model.ReverseGeocodeResponse;
import software.amazon.awssdk.services.geoplaces.model.ReverseGeocodeResultItem;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "sheltertrust.location.provider=aws", "sheltertrust.location.aws-region=ap-southeast-2"
})
class AdminLocationHttpTests {
    @MockitoBean private GeoPlacesClient places;
    @Autowired private AppUsersService users;
    @Autowired private JwtService tokens;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper json;
    @LocalServerPort private int port;

    @DynamicPropertySource
    static void credentials(DynamicPropertyRegistry registry) {
        String secret = Base64.getEncoder().encodeToString(new SecureRandom().generateSeed(32));
        registry.add("sheltertrust.security.jwt-secret", () -> secret);
    }

    @Test
    void adminCanSearchAndReverseGeocodeWithTheExistingAwsAdapter() throws Exception {
        var address = Address.builder().label("Fixture Winter Hall").build();
        when(places.geocode(any(GeocodeRequest.class))).thenReturn(GeocodeResponse.builder()
                .resultItems(GeocodeResultItem.builder().address(address).placeId("fixture")
                        .position(151.2, -33.8).build()).build());
        when(places.reverseGeocode(any(ReverseGeocodeRequest.class))).thenReturn(ReverseGeocodeResponse.builder()
                .resultItems(ReverseGeocodeResultItem.builder().address(address).placeId("fixture")
                        .position(151.2, -33.8).build()).build());
        var admin = users.createUser(new CreateAppUserRequest("Admin location fixture",
                UUID.randomUUID() + "@example.test", null, null, Role.ADMIN));
        try (var client = HttpClient.newHttpClient()) {
            String token = tokens.issue(admin.id(), 0).getTokenValue();
            var search = post(client, "/geocode", token, """
                    {"address":"Fixture Winter Hall"}
                    """);
            assertThat(search.statusCode()).isEqualTo(200);
            var candidate = json.readTree(search.body()).path("candidates").get(0);
            assertThat(candidate.path("formattedAddress").asText()).isEqualTo("Fixture Winter Hall");
            assertThat(candidate.path("latitude").asDouble()).isEqualTo(-33.8);
            assertThat(candidate.path("longitude").asDouble()).isEqualTo(151.2);

            var reverse = post(client, "/reverse-geocode", token, """
                    {"latitude":-33.8,"longitude":151.2}
                    """);
            assertThat(reverse.statusCode()).isEqualTo(200);
            assertThat(json.readTree(reverse.body()).path("candidates").get(0).path("formattedAddress").asText())
                    .isEqualTo("Fixture Winter Hall");
        } finally {
            jdbc.update("delete from app_user where id = ?", admin.id());
        }
    }

    private HttpResponse<String> post(HttpClient client, String path, String token, String body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/locations" + path))
                .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + token).POST(HttpRequest.BodyPublishers.ofString(body)).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
