package com.mani.sheltertrust.location;

import com.mani.sheltertrust.allocation.DistanceProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.georoutes.GeoRoutesClient;
import software.amazon.awssdk.services.georoutes.model.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static com.mani.sheltertrust.location.LocationFailure.Kind.*;

@Component
@ConditionalOnProperty(name = "sheltertrust.location.provider", havingValue = "aws")
class AwsLocationDistanceProvider implements DistanceProvider {
    // The unbounded car matrix supports at most 100 pairs and 15 origins.
    private static final int MAX_MATRIX_PAIRS = 100;
    private static final int MAX_MATRIX_ORIGINS = 15;
    private final GeoRoutesClient routes;
    private final AwsLocationCalls calls;
    private final int maxPairs;
    private final int maxRequests;
    private final long planTimeoutNanos;
    private final long callTimeoutNanos;

    AwsLocationDistanceProvider(GeoRoutesClient routes, AwsLocationCalls calls,
                                @Value("${sheltertrust.location.max-plan-pairs}") int maxPairs,
                                @Value("${sheltertrust.location.max-plan-requests}") int maxRequests,
                                @Value("${sheltertrust.location.plan-timeout-ms}") int planTimeout,
                                @Value("${sheltertrust.location.call-timeout-ms}") int callTimeout) {
        if (maxPairs < 1 || maxRequests < 1 || planTimeout < 1 || planTimeout > 120000) {
            throw new IllegalArgumentException("Location plan limits must be positive and the timeout at most 120000 ms");
        }
        this.routes = routes;
        this.calls = calls;
        this.maxPairs = maxPairs;
        this.maxRequests = maxRequests;
        this.planTimeoutNanos = TimeUnit.MILLISECONDS.toNanos(planTimeout);
        this.callTimeoutNanos = TimeUnit.MILLISECONDS.toNanos(callTimeout);
    }

    @Override
    public DistanceSource source() {
        return DistanceSource.AWS_ROAD;
    }

    @Override
    public BigDecimal distanceKm(String origin, String destination) {
        throw missingCoordinates();
    }

    @Override
    public Map<Leg, BigDecimal> distances(Set<Leg> legs) {
        Map<Leg, Pair> inputs = new LinkedHashMap<>();
        for (Leg leg : legs) {
            if (leg.origin().point() == null || leg.destination().point() == null) {
                throw missingCoordinates();
            }
            inputs.put(leg, new Pair(leg.origin().point(), leg.destination().point()));
        }

        Map<Pair, BigDecimal> result = new LinkedHashMap<>();
        Map<GeoPoint, List<GeoPoint>> byOrigin = new LinkedHashMap<>();
        for (Pair pair : new java.util.LinkedHashSet<>(inputs.values())) {
            if (pair.origin().equals(pair.destination())) {
                result.put(pair, BigDecimal.ZERO);
            } else {
                byOrigin.computeIfAbsent(pair.origin(), key -> new ArrayList<>()).add(pair.destination());
            }
        }

        long pairCount = byOrigin.values().stream().mapToLong(List::size).sum();
        List<Batch> batches = batches(byOrigin);
        if (pairCount > maxPairs || batches.size() > maxRequests) {
            throw new LocationFailure(LOCATION_LIMIT_EXCEEDED, "This plan exceeds the configured routing request budget");
        }

        long deadline = System.nanoTime() + planTimeoutNanos;
        if (pairCount == 1) {
            var origin = byOrigin.entrySet().iterator().next();
            var pair = new Pair(origin.getKey(), origin.getValue().getFirst());
            result.put(pair, route(pair, deadline));
        } else {
            for (Batch batch : batches) {
                matrix(batch, result, deadline);
            }
        }
        Map<Leg, BigDecimal> mapped = new LinkedHashMap<>();
        inputs.forEach((leg, pair) -> mapped.put(leg, result.get(pair)));
        return mapped;
    }

    private static List<Batch> batches(Map<GeoPoint, List<GeoPoint>> byOrigin) {
        Map<List<GeoPoint>, List<GeoPoint>> byDestinationSet = new LinkedHashMap<>();
        byOrigin.forEach((origin, destinations) -> {
            List<GeoPoint> sorted = destinations.stream().sorted(java.util.Comparator
                    .comparingDouble(GeoPoint::latitude).thenComparingDouble(GeoPoint::longitude)).toList();
            byDestinationSet.computeIfAbsent(sorted, key -> new ArrayList<>()).add(origin);
        });
        List<Batch> batches = new ArrayList<>();
        byDestinationSet.forEach((destinations, origins) -> {
            for (int d = 0; d < destinations.size(); d += MAX_MATRIX_PAIRS) {
                List<GeoPoint> columns = destinations.subList(d, Math.min(destinations.size(), d + MAX_MATRIX_PAIRS));
                int rowsPerBatch = Math.min(MAX_MATRIX_ORIGINS, MAX_MATRIX_PAIRS / columns.size());
                for (int o = 0; o < origins.size(); o += rowsPerBatch) {
                    batches.add(new Batch(origins.subList(o, Math.min(origins.size(), o + rowsPerBatch)), columns));
                }
            }
        });
        return batches;
    }

    private BigDecimal route(Pair pair, long deadline) {
        var request = CalculateRoutesRequest.builder().origin(pair.origin().awsPosition())
                .destination(pair.destination().awsPosition()).travelMode(RouteTravelMode.CAR)
                .optimizeRoutingFor(RoutingObjective.SHORTEST_ROUTE).legAdditionalFeatures(RouteLegAdditionalFeature.SUMMARY).build();
        var response = calls.call(1, () -> routes.calculateRoutes(request.toBuilder()
                .overrideConfiguration(config -> config.apiCallTimeout(remaining(deadline))).build()));
        if (response.routes().isEmpty()) {
            throw unreachable();
        }
        var summary = response.routes().getFirst().summary();
        return kilometers(summary == null ? null : summary.distance());
    }

    private void matrix(Batch batch, Map<Pair, BigDecimal> result, long deadline) {
        var request = CalculateRouteMatrixRequest.builder()
                .origins(batch.origins().stream().map(point -> RouteMatrixOrigin.builder()
                        .position(point.awsPosition()).build()).toList())
                .destinations(batch.destinations().stream().map(point -> RouteMatrixDestination.builder()
                        .position(point.awsPosition()).build()).toList())
                .routingBoundary(boundary -> boundary.unbounded(true)).travelMode(RouteMatrixTravelMode.CAR)
                .optimizeRoutingFor(RoutingObjective.SHORTEST_ROUTE).build();
        var response = calls.call(batch.origins().size() * batch.destinations().size(), () ->
                routes.calculateRouteMatrix(request.toBuilder()
                        .overrideConfiguration(config -> config.apiCallTimeout(remaining(deadline))).build()));
        var rows = response.routeMatrix();
        if (rows.size() != batch.origins().size()) {
            throw AwsLocationCalls.unavailable();
        }
        for (int o = 0; o < rows.size(); o++) {
            var row = rows.get(o);
            if (row.size() != batch.destinations().size()) {
                throw AwsLocationCalls.unavailable();
            }
            for (int d = 0; d < row.size(); d++) {
                var cell = row.get(d);
                if (cell.error() != null) {
                    switch (cell.error()) {
                        case NO_MATCH, NO_MATCH_DESTINATION, NO_MATCH_ORIGIN, NO_ROUTE -> throw unreachable();
                        default -> throw AwsLocationCalls.unavailable();
                    }
                }
                result.put(new Pair(batch.origins().get(o), batch.destinations().get(d)), kilometers(cell.distance()));
            }
        }
        if (response.errorCount() != null && response.errorCount() > 0) {
            throw AwsLocationCalls.unavailable();
        }
    }

    private java.time.Duration remaining(long deadline) {
        long nanos = deadline - System.nanoTime();
        if (nanos <= 0) {
            throw new LocationFailure(LOCATION_TIMEOUT, "The location provider timed out. Try again.");
        }
        return java.time.Duration.ofNanos(Math.min(nanos, callTimeoutNanos));
    }

    private static BigDecimal kilometers(Long meters) {
        if (meters == null || meters < 0 || meters > 4_294_967_295L) {
            throw AwsLocationCalls.unavailable();
        }
        return BigDecimal.valueOf(meters, 3);
    }

    private static LocationFailure unreachable() {
        return new LocationFailure(ROUTE_UNREACHABLE, "No road route was available for a required pair of locations");
    }

    static LocationFailure missingCoordinates() {
        return new LocationFailure(COORDINATES_REQUIRED, "Verify and supply coordinates for the request and eligible shelters");
    }

    private record Pair(GeoPoint origin, GeoPoint destination) {}
    private record Batch(List<GeoPoint> origins, List<GeoPoint> destinations) {}
}
