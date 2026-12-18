package com.mani.sheltertrust.allocation;

import com.mani.sheltertrust.allocation.DistanceProvider.Leg;
import com.mani.sheltertrust.allocation.MinimumCostFlow.Cost;
import com.mani.sheltertrust.location.DistanceSource;
import com.mani.sheltertrust.location.GeoPoint;
import com.mani.sheltertrust.location.RoutingLocation;
import com.mani.sheltertrust.allocation.MinimumCostFlow.Edge;
import com.mani.sheltertrust.exception.InvalidBusinessOperationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.Objects;
import java.util.UUID;

@Component
public class AllocationEngine {
    private static final BigDecimal MAX_DISTANCE = new BigDecimal("9999999.99");
    private static final int DEFAULT_MAX_GRAPH_ELEMENTS = 10_000;

    private final DistanceProvider distances;
    private final int maxGraphElements;

    public AllocationEngine(DistanceProvider distances) {
        this(distances, DEFAULT_MAX_GRAPH_ELEMENTS);
    }

    @Autowired
    public AllocationEngine(DistanceProvider distances,
                            @Value("${sheltertrust.allocation.max-graph-elements:${ALLOCATION_MAX_GRAPH_ELEMENTS:"
                                    + DEFAULT_MAX_GRAPH_ELEMENTS + "}}") int maxGraphElements) {
        if (maxGraphElements <= 0) {
            throw new IllegalArgumentException("The allocation graph limit must be positive");
        }
        this.distances = distances;
        this.maxGraphElements = maxGraphElements;
    }

    public Result calculate(String origin, int totalPeople, int wheelchairUsers, List<ShelterSnapshot> inventory) {
        return calculate(new RoutingLocation(origin, null), totalPeople, wheelchairUsers, inventory);
    }

    public DistanceSource distanceSource() {
        return distances.source();
    }

    public Result calculate(RoutingLocation origin, int totalPeople, int wheelchairUsers, List<ShelterSnapshot> inventory) {
        if (totalPeople <= 0 || wheelchairUsers < 0 || wheelchairUsers > totalPeople) {
            throw new IllegalArgumentException("Invalid accommodation demand");
        }

        checkGraphSize(inventory);
        List<ShelterSnapshot> eligible = inventory.stream().filter(ShelterSnapshot::eligible)
                .sorted(Comparator.comparing(ShelterSnapshot::id)).toList();
        Map<Leg, BigDecimal> road = distances.distances(requiredLegs(origin, eligible));
        List<Candidate> candidates = eligible.stream()
                .map(stock -> new Candidate(stock, distance(road, new Leg(origin, stock.routingLocation()))))
                .sorted(Comparator.comparing(Candidate::distanceKm).thenComparing(candidate -> candidate.stock().id()))
                .toList();

        int otherPeople = totalPeople - wheelchairUsers;
        int baseline = baseline(candidates, totalPeople, otherPeople);
        if (candidates.isEmpty()) {
            return new Result(baseline, List.of(), List.of());
        }

        int shelters = candidates.size();
        int source = 3 * shelters;
        int wheelchair = source + 1;
        int other = source + 2;
        int sink = source + 3;
        MinimumCostFlow flow = new MinimumCostFlow(sink + 1);
        flow.connect(wheelchair, sink, wheelchairUsers, Cost.ZERO);
        flow.connect(other, sink, otherPeople, Cost.ZERO);

        List<PlacementEdges> placements = new ArrayList<>();
        List<Route> routes = new ArrayList<>();
        // Each shelter has separate nodes for placements, donations and incoming blankets.
        for (int i = 0; i < shelters; i++) {
            Candidate candidate = candidates.get(i);
            ShelterSnapshot stock = candidate.stock();
            flow.connect(source, i, stock.usableCapacity(), Cost.ZERO);
            flow.connect(source, shelters + i, stock.transferableBlankets(), Cost.ZERO);
            flow.connect(2 * shelters + i, i, stock.blanketShortage(), Cost.ZERO);

            long cents = hundredths(candidate.distanceKm());
            Edge general = flow.connect(i, other, otherPeople, new Cost(1, 0, cents, 0));
            Edge accessible = flow.connect(i, wheelchair, stock.wheelchairAccessible() ? wheelchairUsers : 0,
                    new Cost(0, 0, cents, 0));
            placements.add(new PlacementEdges(candidate, general, accessible));
        }

        for (int i = 0; i < shelters; i++) {
            ShelterSnapshot donor = candidates.get(i).stock();
            if (donor.transferableBlankets() == 0) {
                continue;
            }
            for (int j = 0; j < shelters; j++) {
                ShelterSnapshot recipient = candidates.get(j).stock();
                int capacity = Math.min(donor.transferableBlankets(), recipient.blanketShortage());
                if (i != j && capacity > 0) {
                    long cents = hundredths(distance(road, new Leg(donor.routingLocation(), recipient.routingLocation())));
                    Edge edge = flow.connect(shelters + i, 2 * shelters + j, capacity, new Cost(0, 1, 0, cents));
                    routes.add(new Route(donor.id(), recipient.id(), edge));
                }
            }
        }

        flow.maximize(source, sink, totalPeople);
        List<Placement> allocations = placements.stream()
                .filter(placement -> placement.general().flow() + placement.accessible().flow() > 0)
                .map(PlacementEdges::result)
                .toList();
        List<Transfer> transfers = routes.stream()
                .filter(route -> route.edge().flow() > 0)
                .map(route -> new Transfer(route.donor(), route.recipient(), route.edge().flow()))
                .toList();
        return new Result(baseline, allocations, transfers);
    }

    private void checkGraphSize(List<ShelterSnapshot> inventory) {
        long shelters = 0;
        long donors = 0;
        long recipients = 0;
        long selfRoutes = 0;
        for (ShelterSnapshot stock : inventory) {
            if (!stock.eligible()) {
                continue;
            }
            shelters++;
            boolean donor = stock.transferableBlankets() > 0;
            boolean recipient = stock.blanketShortage() > 0;
            if (donor) {
                donors++;
            }
            if (recipient) {
                recipients++;
            }
            if (donor && recipient) {
                selfRoutes++;
            }
        }
        if (shelters == 0) {
            return;
        }

        // Three nodes and five forward edges per shelter, plus four shared nodes and two demand edges.
        long nodes = 3 * shelters + 4;
        long forwardEdges = 5 * shelters + 2 + donors * recipients - selfRoutes;
        // Each forward edge has a reverse edge. Compare before doubling the edge count.
        if (nodes > maxGraphElements || forwardEdges > (maxGraphElements - nodes) / 2) {
            throw new InvalidBusinessOperationException(
                    "Allocation graph exceeds the configured limit of " + maxGraphElements
                            + " elements (requires " + nodes + " nodes and " + forwardEdges + " edge pairs)");
        }
    }

    private static int baseline(List<Candidate> candidates, int totalPeople, int otherPeople) {
        long capacity = 0;
        long accessibleCapacity = 0;
        for (Candidate candidate : candidates) {
            ShelterSnapshot stock = candidate.stock();
            capacity += stock.usableCapacity();
            if (stock.wheelchairAccessible()) {
                accessibleCapacity += stock.usableCapacity();
            }
        }
        // Every place can serve general demand; only accessible places can serve wheelchair demand.
        return (int) Math.min(totalPeople, Math.min(capacity, accessibleCapacity + otherPeople));
    }

    private static Set<Leg> requiredLegs(RoutingLocation origin, List<ShelterSnapshot> eligible) {
        Set<Leg> legs = new LinkedHashSet<>();
        eligible.forEach(stock -> legs.add(new Leg(origin, stock.routingLocation())));
        List<ShelterSnapshot> recipients = eligible.stream().filter(stock -> stock.blanketShortage() > 0).toList();
        for (ShelterSnapshot donor : eligible) {
            if (donor.transferableBlankets() > 0) {
                recipients.stream().filter(stock -> !donor.id().equals(stock.id()))
                        .forEach(stock -> legs.add(new Leg(donor.routingLocation(), stock.routingLocation())));
            }
        }
        return legs;
    }

    private static BigDecimal distance(Map<Leg, BigDecimal> road, Leg leg) {
        BigDecimal distance = Objects.requireNonNull(road.get(leg),
                "Distance provider must supply a distance");
        if (distance.signum() < 0 || distance.compareTo(MAX_DISTANCE) > 0) {
            throw new IllegalArgumentException("Distance must be between 0 and " + MAX_DISTANCE + " km");
        }
        return distance.setScale(2, RoundingMode.HALF_UP);
    }

    private static long hundredths(BigDecimal distance) {
        return distance.movePointRight(2).longValueExact();
    }

    public record ShelterSnapshot(UUID id, String location, boolean hasWater, boolean hasToilets,
                                  boolean wheelchairAccessible, int availableBeds, int availableBlankets,
                                  int usableCapacity, int transferableBlankets, GeoPoint point) {
        public ShelterSnapshot(UUID id, String location, boolean hasWater, boolean hasToilets, boolean wheelchairAccessible,
                               int availableBeds, int availableBlankets, int usableCapacity, int transferableBlankets) {
            this(id, location, hasWater, hasToilets, wheelchairAccessible, availableBeds, availableBlankets,
                    usableCapacity, transferableBlankets, null);
        }

        public RoutingLocation routingLocation() {
            return new RoutingLocation(location, point);
        }

        boolean eligible() {
            return hasWater && hasToilets;
        }

        int blanketShortage() {
            return Math.max(0, availableBeds - availableBlankets);
        }
    }

    public record Result(int baselinePeople, List<Placement> allocations, List<Transfer> transfers) {
    }

    public record Placement(UUID shelterId, int people, int wheelchairUsers, BigDecimal distanceKm) {
    }

    public record Transfer(UUID donorId, UUID recipientId, int blankets) {
    }

    private record Candidate(ShelterSnapshot stock, BigDecimal distanceKm) {
    }

    private record PlacementEdges(Candidate candidate, Edge general, Edge accessible) {
        Placement result() {
            return new Placement(candidate.stock().id(), general.flow() + accessible.flow(), accessible.flow(),
                    candidate.distanceKm());
        }
    }

    private record Route(UUID donor, UUID recipient, Edge edge) {
    }
}
