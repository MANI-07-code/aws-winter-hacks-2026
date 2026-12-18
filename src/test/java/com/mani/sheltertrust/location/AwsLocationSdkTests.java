package com.mani.sheltertrust.location;

import com.mani.sheltertrust.allocation.DistanceProvider.Leg;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.exception.ApiCallTimeoutException;
import software.amazon.awssdk.services.geoplaces.GeoPlacesClient;
import software.amazon.awssdk.services.geoplaces.model.*;
import software.amazon.awssdk.services.georoutes.GeoRoutesClient;
import software.amazon.awssdk.services.georoutes.model.CalculateRouteMatrixRequest;
import software.amazon.awssdk.services.georoutes.model.CalculateRouteMatrixResponse;
import software.amazon.awssdk.services.georoutes.model.CalculateRoutesRequest;
import software.amazon.awssdk.services.georoutes.model.CalculateRoutesResponse;
import software.amazon.awssdk.services.georoutes.model.Route;
import software.amazon.awssdk.services.georoutes.model.RouteSummary;
import software.amazon.awssdk.services.georoutes.model.RouteMatrixEntry;
import software.amazon.awssdk.services.georoutes.model.RouteMatrixErrorCode;

import java.math.BigDecimal;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static com.mani.sheltertrust.location.LocationFailure.Kind.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AwsLocationSdkTests {
    private static final GeoPoint A = new GeoPoint(10, 30);
    private static final GeoPoint B = new GeoPoint(11, 31);
    private static final GeoPoint C = new GeoPoint(12, 32);
    private final GeoRoutesClient routes = mock(GeoRoutesClient.class);
    private final GeoPlacesClient places = mock(GeoPlacesClient.class);
    private final AwsLocationCalls calls = new AwsLocationCalls(2, 1000);
    private final AwsLocationDistanceProvider provider = new AwsLocationDistanceProvider(routes, calls, 400, 24, 12000, 5000);

    @Test
    void validatesModeAndRegionBeforeAnyCredentialLookup() {
        assertThat(new LocationMode("simulated").aws()).isFalse();
        assertThat(new LocationMode("aws").aws()).isTrue();
        assertThatThrownBy(() -> new LocationMode("surprise")).hasMessageContaining("LOCATION_PROVIDER");
        var configuration = new AwsLocationConfiguration();
        assertThat(configuration.locationRegion("ap-south-1"))
                .isEqualTo(software.amazon.awssdk.regions.Region.AP_SOUTH_1);
        assertThatThrownBy(() -> configuration.locationRegion("")).hasMessageContaining("AWS_REGION");
        assertThatThrownBy(() -> configuration.locationRegion("xx-example-9")).hasMessageContaining("AWS_REGION");
    }

    @Test
    void createsBothSdkClientsWithoutResolvingCredentialsOrCallingAws() {
        var configuration = new AwsLocationConfiguration();
        var region = configuration.locationRegion("ap-south-1");
        var timeouts = configuration.locationTimeouts(5000, 2000);
        try (var credentials = configuration.locationCredentials();
             var placesClient = configuration.locationPlaces(region, credentials, timeouts);
             var routesClient = configuration.locationRoutes(region, credentials, timeouts)) {
            assertThat(placesClient.serviceClientConfiguration().region()).isEqualTo(region);
            assertThat(routesClient.serviceClientConfiguration().region()).isEqualTo(region);
        }
    }

    @Test
    void forwardReturnsAllCandidatesAndRequestsStorageRights() {
        when(places.geocode(any(GeocodeRequest.class))).thenAnswer(call -> {
            GeocodeRequest request = call.getArgument(0);
            assertThat(request.queryText()).isEqualTo("Example address");
            assertThat(request.intendedUse()).isEqualTo(GeocodeIntendedUse.STORAGE);
            assertThat(request.maxResults()).isEqualTo(5);
            return GeocodeResponse.builder().resultItems(
                    GeocodeResultItem.builder().address(address("East")).placeId("east").position(A.awsPosition()).build(),
                    GeocodeResultItem.builder().address(address("West")).placeId("west").position(B.awsPosition()).build())
                    .build();
        });
        var result = new AwsGeocodingService(places, calls).geocode(" Example address ");
        assertThat(result.candidates()).containsExactly(new AwsGeocodingService.Candidate("East", 10, 30, "east"),
                new AwsGeocodingService.Candidate("West", 11, 31, "west"));
    }

    @Test
    void reverseMapsAddressButPreservesRequestedPointAndHandlesNoMatch() {
        when(places.reverseGeocode(any(ReverseGeocodeRequest.class))).thenAnswer(call -> {
            ReverseGeocodeRequest request = call.getArgument(0);
            assertThat(request.queryPosition()).containsExactly(30.0, 10.0);
            assertThat(request.intendedUse()).isEqualTo(ReverseGeocodeIntendedUse.STORAGE);
            return ReverseGeocodeResponse.builder().resultItems(ReverseGeocodeResultItem.builder()
                    .address(address("Near A")).position(B.awsPosition()).placeId("near").build()).build();
        }).thenReturn(ReverseGeocodeResponse.builder().build());
        var service = new AwsGeocodingService(places, calls);
        var result = service.reverse(A);
        assertThat(result.latitude()).isEqualTo(10);
        assertThat(result.longitude()).isEqualTo(30);
        assertThat(result.candidates()).containsExactly(new AwsGeocodingService.Candidate("Near A", 11, 31, "near"));
        assertThat(service.reverse(A).candidates()).isEmpty();
        when(places.geocode(any(GeocodeRequest.class))).thenReturn(GeocodeResponse.builder().build());
        assertThat(service.geocode("No match").candidates()).isEmpty();
    }

    @Test
    void singleRouteUsesLongitudeFirstAndConvertsMetersToKilometers() {
        when(routes.calculateRoutes(any(CalculateRoutesRequest.class))).thenAnswer(call -> {
            CalculateRoutesRequest request = call.getArgument(0);
            assertThat(request.origin()).containsExactly(30.0, 10.0);
            assertThat(request.destination()).containsExactly(31.0, 11.0);
            return CalculateRoutesResponse.builder().routes(Route.builder()
                    .summary(RouteSummary.builder().distance(12345L).build()).build()).build();
        });
        Leg leg = leg(A, B);
        assertThat(provider.distances(Set.of(leg))).containsEntry(leg, new BigDecimal("12.345"));
    }

    @Test
    void matrixKeepsDirectionalCostsAndDeduplicatesIdenticalPositions() {
        when(routes.calculateRouteMatrix(any(CalculateRouteMatrixRequest.class))).thenAnswer(call -> {
            CalculateRouteMatrixRequest request = call.getArgument(0);
            assertThat(request.routingBoundary().unbounded()).isTrue();
            var origin = request.origins().getFirst().position();
            var entries = request.destinations().stream().map(destination -> RouteMatrixEntry.builder()
                    .distance(origin.equals(A.awsPosition()) ? 1234L : 7654L).duration(10L).build()).toList();
            return CalculateRouteMatrixResponse.builder().routeMatrix(List.of(entries)).errorCount(0).build();
        });
        Leg sameAsForward = new Leg(new RoutingLocation("different label", A), new RoutingLocation("same place", B));
        Leg forward = leg(A, B);
        Leg backward = leg(B, A);
        Leg colocated = leg(A, A);
        var distances = provider.distances(new LinkedHashSet<>(List.of(forward, backward, colocated, sameAsForward)));
        assertThat(distances).containsEntry(forward, new BigDecimal("1.234"))
                .containsEntry(backward, new BigDecimal("7.654")).containsEntry(colocated, BigDecimal.ZERO)
                .containsEntry(sameAsForward, new BigDecimal("1.234"));
        verify(routes, times(2)).calculateRouteMatrix(any(CalculateRouteMatrixRequest.class));
        verify(routes, never()).calculateRoutes(any(CalculateRoutesRequest.class));
    }

    @Test
    void partialMatrixDistinguishesUnreachableFromProviderFailure() {
        var success = RouteMatrixEntry.builder().distance(1000L).duration(1L).build();
        when(routes.calculateRouteMatrix(any(CalculateRouteMatrixRequest.class)))
                .thenReturn(matrix(success, RouteMatrixErrorCode.NO_ROUTE), matrix(success, RouteMatrixErrorCode.OTHER),
                        CalculateRouteMatrixResponse.builder().routeMatrix(List.of(List.of(success))).build());
        Set<Leg> legs = Set.of(leg(A, B), leg(A, C));
        assertKind(() -> provider.distances(legs), ROUTE_UNREACHABLE);
        assertKind(() -> provider.distances(legs), LOCATION_UNAVAILABLE);
        assertKind(() -> provider.distances(legs), LOCATION_UNAVAILABLE);
    }

    @Test
    void timeoutsAndThrottlingAreSanitizedAndNeverFallBack() {
        when(routes.calculateRoutes(any(CalculateRoutesRequest.class)))
                .thenThrow(ApiCallTimeoutException.create(1000))
                .thenThrow(software.amazon.awssdk.services.georoutes.model.ThrottlingException.builder()
                        .message("private service details").statusCode(429).build())
                .thenReturn(CalculateRoutesResponse.builder().build());
        Set<Leg> legs = Set.of(leg(A, B));
        assertKind(() -> provider.distances(legs), LOCATION_TIMEOUT);
        assertKind(() -> provider.distances(legs), LOCATION_THROTTLED);
        assertKind(() -> provider.distances(legs), ROUTE_UNREACHABLE);
        verify(routes, never()).calculateRouteMatrix(any(CalculateRouteMatrixRequest.class));
    }

    @Test
    void invalidMissingAndOversizedRoutingInputsFailBeforeAnyCalls() {
        assertThat(GeoPoint.validPair(null, null)).isTrue();
        assertThat(GeoPoint.validPair(1.0, null)).isFalse();
        assertThat(GeoPoint.validPair(Double.NaN, 12.0)).isFalse();
        assertThat(GeoPoint.validPair(0.0, Double.POSITIVE_INFINITY)).isFalse();
        assertThat(GeoPoint.validPair(90.0, -180.0)).isTrue();
        assertThat(GeoPoint.validPair(-90.1, 0.0)).isFalse();
        assertThat(GeoPoint.validPair(0.0, 180.1)).isFalse();
        assertKind(() -> provider.distances(Set.of(leg(null, B))), COORDINATES_REQUIRED);
        var limited = new AwsLocationDistanceProvider(routes, calls, 1, 1, 12000, 5000);
        assertKind(() -> limited.distances(Set.of(leg(A, B), leg(A, C))), LOCATION_LIMIT_EXCEEDED);
        verifyNoInteractions(routes);
    }

    @Test
    void matrixRequestsStayWithinServiceLimits() {
        when(routes.calculateRouteMatrix(any(CalculateRouteMatrixRequest.class))).thenAnswer(call -> {
            CalculateRouteMatrixRequest request = call.getArgument(0);
            assertThat(request.origins().size()).isLessThanOrEqualTo(15);
            assertThat(request.origins().size() * request.destinations().size()).isLessThanOrEqualTo(100);
            var row = request.destinations().stream().map(ignored -> RouteMatrixEntry.builder()
                    .distance(1500L).duration(1L).build()).toList();
            return CalculateRouteMatrixResponse.builder().routeMatrix(request.origins().stream().map(ignored -> row).toList())
                    .errorCount(0).build();
        });
        Set<Leg> legs = new LinkedHashSet<>();
        for (int origin = 0; origin < 16; origin++) {
            for (int destination = 0; destination < 8; destination++) {
                legs.add(leg(new GeoPoint(origin, 30), new GeoPoint(destination, 31)));
            }
        }
        assertThat(provider.distances(legs)).hasSize(128);
        verify(routes, times(2)).calculateRouteMatrix(any(CalculateRouteMatrixRequest.class));
    }

    private static Address address(String value) {
        return Address.builder().label(value).build();
    }

    private static Leg leg(GeoPoint origin, GeoPoint destination) {
        return new Leg(new RoutingLocation("origin", origin), new RoutingLocation("destination", destination));
    }

    private static CalculateRouteMatrixResponse matrix(RouteMatrixEntry entry, RouteMatrixErrorCode error) {
        return CalculateRouteMatrixResponse.builder().routeMatrix(List.of(List.of(entry,
                RouteMatrixEntry.builder().distance(0L).error(error).build()))).errorCount(1).build();
    }

    private static void assertKind(Runnable call, LocationFailure.Kind kind) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(LocationFailure.class,
                failure -> assertThat(failure.kind()).isEqualTo(kind)).hasMessageNotContaining("private service details");
    }
}
