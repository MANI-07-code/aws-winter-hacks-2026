package com.mani.sheltertrust.allocation;

import com.mani.sheltertrust.allocation.AllocationEngine.Result;
import com.mani.sheltertrust.allocation.AllocationEngine.ShelterSnapshot;
import com.mani.sheltertrust.allocation.AllocationEngine.Transfer;
import com.mani.sheltertrust.exception.InvalidBusinessOperationException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

class AllocationEngineTests {
    private static final String ORIGIN = "Test request";
    private final AllocationEngine engine = new AllocationEngine((from, to) -> BigDecimal.ONE);

    @Test
    void accessibilityGreedyTrapDoesNotGiveAccessiblePlacesToFlexibleDemand() {
        Result result = calculate(4, 2, site(1, 2, 2, true), site(2, 2, 2, false));

        assertThat(result.baselinePeople()).isEqualTo(4);
        assertThat(result.allocations())
                .extracting(AllocationEngine.Placement::shelterId, AllocationEngine.Placement::people,
                        AllocationEngine.Placement::wheelchairUsers)
                .containsExactly(tuple(id(1), 2, 2), tuple(id(2), 2, 0));
        assertThat(result.transfers()).isEmpty();
    }

    @Test
    void destinationGreedyTrapSendsBothBlanketsToTheAccessibleShelter() {
        Result result = calculate(8, 4, site(1, 2, 4, false), site(2, 5, 2, true), site(3, 4, 2, false));

        assertThat(result.baselinePeople()).isEqualTo(6);
        assertThat(score(result)).isEqualTo(new Score(8, 4, 2, 2));
        assertThat(result.transfers()).containsExactly(new Transfer(id(1), id(2), 2));
    }

    @Test
    void tiesOnTotalAccommodationFavorWheelchairUsersBeforeTransfersAndDistance() {
        Result result = calculate(6, 3, site(1, 1, 2, true), site(2, 2, 1, true), site(3, 2, 1, false));

        assertThat(result.baselinePeople()).isEqualTo(3);
        assertThat(score(result)).isEqualTo(new Score(4, 3, 1, 1));
        assertThat(result.transfers()).containsExactly(new Transfer(id(1), id(2), 1));

        Result sameTotal = calculate(4, 2, site(1, 2, 0, true), site(2, 2, 4, false), site(3, 2, 2, true));
        assertThat(score(sameTotal)).isEqualTo(new Score(4, 2, 0, 0));
    }

    @Test
    void reportsInsufficientResourcesAndHonorsZeroSurplus() {
        Result result = calculate(12, 1, site(1, 5, 3, true), site(2, 6, 6, true));

        assertThat(result.baselinePeople()).isEqualTo(9);
        assertThat(score(result)).isEqualTo(new Score(9, 1, 0, 0));
        assertThat(result.transfers()).isEmpty();
    }

    @Test
    void surplusAloneDoesNotJustifyATransfer() {
        Result result = calculate(6, 0, site(1, 2, 8, true), site(2, 1, 9, false));

        assertThat(result.baselinePeople()).isEqualTo(3);
        assertThat(score(result)).isEqualTo(new Score(3, 0, 0, 0));
        assertThat(result.transfers()).isEmpty();
    }

    @Test
    void filtersBothFacilitiesAndNeverPlacesAWheelchairUserAtAnInaccessibleShelter() {
        Site noWater = new Site(1, 20, 30, 0, 0, false, true, true);
        Site noToilets = new Site(2, 20, 30, 0, 0, true, false, true);
        Site open = site(3, 10, 10, false);

        Result result = calculate(5, 3, noWater, noToilets, open);
        assertThat(result.baselinePeople()).isEqualTo(2);
        assertThat(score(result)).isEqualTo(new Score(2, 0, 0, 0));
        assertThat(result.allocations()).extracting(AllocationEngine.Placement::shelterId).containsExactly(id(3));

        Result none = calculate(5, 3, noWater, noToilets);
        assertThat(none.baselinePeople()).isZero();
        assertThat(none.allocations()).isEmpty();
        assertThat(none.transfers()).isEmpty();
    }

    @Test
    void scenarioABaselineDemoUsesEligibleDonorWhenIneligibleHasNoSurplus() {
        Site a = site(1, 15, 5, false);
        Site b = site(2, 10, 30, true);
        Site c = new Site(3, 12, 12, 0, 0, true, false, false);

        Result result = calculate(25, 2, a, b, c);
        assertThat(result.baselinePeople()).isEqualTo(15);
        assertThat(score(result)).isEqualTo(new Score(25, 2, 10, 10));
        assertThat(result.allocations()).extracting(AllocationEngine.Placement::shelterId, AllocationEngine.Placement::people)
                .containsExactlyInAnyOrder(tuple(id(1), 15), tuple(id(2), 10));
        assertThat(result.transfers()).containsExactly(new Transfer(id(2), id(1), 10));
    }

    @Test
    void scenarioBFacilityIneligibleDonorSuppliesSurplusWithoutAccommodatingPeople() {
        Site a = site(1, 15, 5, false);
        Site b = site(2, 10, 10, true);
        Site c = new Site(3, 12, 30, 0, 0, true, false, false);

        Result result = calculate(25, 2, a, b, c);
        assertThat(result.baselinePeople()).isEqualTo(15);
        assertThat(score(result, List.of(a, b, c))).isEqualTo(new Score(25, 2, 10, 0));
        assertThat(result.allocations()).extracting(AllocationEngine.Placement::shelterId, AllocationEngine.Placement::people)
                .containsExactlyInAnyOrder(tuple(id(1), 15), tuple(id(2), 10));
        assertThat(result.transfers()).containsExactly(new Transfer(id(3), id(1), 10));
    }

    @Test
    void scenarioCPrefersIneligibleDonorOverCloserEligibleDonor() {
        var byDistance = new AllocationEngine((from, to) -> {
            if (from.equals(ORIGIN)) {
                return BigDecimal.valueOf(2);
            }
            // Eligible donor B (site-2) is much closer (1 km) than ineligible donor C (site-3, 10 km).
            return BigDecimal.valueOf(from.equals("site-2") ? 1 : 10);
        });
        List<Site> sites = List.of(
                site(1, 15, 5, false),
                site(2, 10, 30, true),
                new Site(3, 12, 30, 0, 0, true, false, false)
        );
        List<ShelterSnapshot> stock = sites.stream().map(Site::snapshot).toList();

        Result result = byDistance.calculate(ORIGIN, 25, 2, stock);
        assertThat(result.baselinePeople()).isEqualTo(15);
        assertThat(score(result, sites)).isEqualTo(new Score(25, 2, 10, 0));
        assertThat(result.allocations()).extracting(AllocationEngine.Placement::shelterId)
                .containsExactlyInAnyOrder(id(1), id(2));
        assertThat(result.transfers()).containsExactly(new Transfer(id(3), id(1), 10));
    }

    @Test
    void handlesInsufficientIneligibleDonorSurplusAndDistanceBetweenEquallyPrioritizedDonors() {
        Site a = site(1, 15, 5, false);
        Site b = site(2, 10, 10, true);
        Site cLimited = new Site(3, 12, 16, 0, 0, true, false, false);

        Result partial = calculate(25, 2, a, b, cLimited);
        assertThat(partial.baselinePeople()).isEqualTo(15);
        assertThat(score(partial, List.of(a, b, cLimited))).isEqualTo(new Score(19, 2, 4, 0));
        assertThat(partial.transfers()).containsExactly(new Transfer(id(3), id(1), 4));

        var byDistance = new AllocationEngine((from, to) -> {
            if (from.equals(ORIGIN)) {
                return BigDecimal.ONE;
            }
            return BigDecimal.valueOf(from.equals("site-4") ? 2 : 9);
        });
        List<ShelterSnapshot> competing = List.of(
                site(1, 10, 0, false).snapshot(),
                new Site(3, 5, 15, 0, 0, false, true, false).snapshot(),
                new Site(4, 5, 15, 0, 0, true, false, false).snapshot()
        );
        Result preferred = byDistance.calculate(ORIGIN, 10, 0, competing);
        assertThat(preferred.transfers()).containsExactly(new Transfer(id(4), id(1), 10));
    }

    @Test
    void doesNotRequestOriginLegsForDonorOnlySheltersAndCountsThemInGraphLimit() {
        Set<String> requestedLegs = new LinkedHashSet<>();
        var trackingEngine = new AllocationEngine((from, to) -> {
            requestedLegs.add(from + "->" + to);
            return BigDecimal.ONE;
        });
        List<ShelterSnapshot> stock = List.of(
                site(1, 10, 5, false).snapshot(),
                new Site(2, 5, 15, 0, 0, true, false, false).snapshot()
        );
        Result result = trackingEngine.calculate(ORIGIN, 10, 0, stock);
        assertThat(result.transfers()).containsExactly(new Transfer(id(2), id(1), 5));
        assertThat(requestedLegs).doesNotContain(ORIGIN + "->site-2");

        var bounded = new AllocationEngine(this::unexpectedDistanceLookup, 15);
        assertThatThrownBy(() -> bounded.calculate(ORIGIN, 10, 0, stock))
                .isInstanceOf(InvalidBusinessOperationException.class)
                .hasMessageContaining("limit of 15");
    }

    @Test
    void reservesStockAndRespectsMultipleDonorAndRecipientLimits() {
        Site donorA = new Site(1, 3, 8, 1, 2, true, true, false);
        Site donorB = new Site(2, 2, 5, 1, 1, true, true, true);
        Site recipientA = new Site(3, 5, 3, 2, 1, true, true, true);
        Site recipientB = new Site(4, 3, 1, 0, 1, true, true, false);

        Result result = calculate(9, 3, donorA, donorB, recipientA, recipientB);
        assertThat(result.baselinePeople()).isEqualTo(3);
        assertThat(score(result)).isEqualTo(new Score(8, 3, 5, 5));
        assertThat(result.transfers()).extracting(Transfer::donorId).contains(id(1), id(2));
        assertThat(result.transfers()).extracting(Transfer::recipientId).contains(id(3), id(4));
        verifyFeasible(result, List.of(donorA, donorB, recipientA, recipientB), 9, 3);
    }

    @Test
    void minimizesPlacementDistanceBeforeTransferDistanceAndBreaksEqualTiesStably() {
        var byDistance = new AllocationEngine((from, to) -> {
            if (from.equals(ORIGIN)) {
                return BigDecimal.valueOf(to.equals("site-2") ? 1 : 3);
            }
            return BigDecimal.valueOf(from.equals("site-4") ? 1 : 7);
        });
        List<ShelterSnapshot> stock = List.of(site(1, 1, 0, true), site(2, 1, 0, true),
                        site(3, 0, 1, false), site(4, 0, 1, false))
                .stream().map(Site::snapshot).toList();
        Result result = byDistance.calculate(ORIGIN, 1, 1, stock);
        assertThat(result.allocations()).extracting(AllocationEngine.Placement::shelterId).containsExactly(id(2));
        assertThat(result.transfers()).containsExactly(new Transfer(id(4), id(2), 1));

        List<ShelterSnapshot> reversed = new ArrayList<>(stock);
        Collections.reverse(reversed);
        assertThat(engine.calculate(ORIGIN, 1, 1, stock)).isEqualTo(engine.calculate(ORIGIN, 1, 1, reversed));
    }

    @Test
    void handlesLargeIntegerDemandWithoutAddingCapacitiesAsInts() {
        Result result = calculate(Integer.MAX_VALUE, Integer.MAX_VALUE, site(1, Integer.MAX_VALUE,
                Integer.MAX_VALUE, true), site(2, Integer.MAX_VALUE, Integer.MAX_VALUE, true));
        assertThat(result.baselinePeople()).isEqualTo(Integer.MAX_VALUE);
        assertThat(score(result)).isEqualTo(new Score(Integer.MAX_VALUE, Integer.MAX_VALUE, 0, 0));
    }

    @Test
    void includesAllRoutesAtTheExactGraphLimit() {
        List<ShelterSnapshot> stock = List.of(site(1, 2, 4, false).snapshot(), site(2, 4, 2, true).snapshot());
        var bounded = new AllocationEngine((from, to) -> BigDecimal.ONE, 36);

        Result result = bounded.calculate(ORIGIN, 6, 3, stock);

        assertThat(result).isEqualTo(engine.calculate(ORIGIN, 6, 3, stock));
        assertThat(score(result)).isEqualTo(new Score(6, 3, 2, 2));
        assertThat(result.transfers()).containsExactly(new Transfer(id(1), id(2), 2));
    }

    @Test
    void rejectsAGraphOneElementOverTheLimitBeforeLookingUpDistances() {
        List<ShelterSnapshot> stock = List.of(site(1, 2, 4, false).snapshot(), site(2, 4, 2, true).snapshot());
        var bounded = new AllocationEngine(this::unexpectedDistanceLookup, 35);

        assertThatThrownBy(() -> bounded.calculate(ORIGIN, 6, 3, stock))
                .isInstanceOf(InvalidBusinessOperationException.class)
                .hasMessageContaining("limit of 35").hasMessageContaining("10 nodes and 13 edge pairs");
    }

    @Test
    void rejectsTheDenseAuditScenarioBeforeBuildingRoutes() {
        var bounded = new AllocationEngine(this::unexpectedDistanceLookup);

        assertThatThrownBy(() -> bounded.calculate(ORIGIN, 1, 0, denseStock(1_500)))
                .isInstanceOf(InvalidBusinessOperationException.class)
                .hasMessageContaining("limit of 10000").hasMessageContaining("2265002 edge pairs");
    }

    @Test
    void countsRoutesBeyondTheIntegerRangeWithoutWrapping() {
        var bounded = new AllocationEngine(this::unexpectedDistanceLookup, Integer.MAX_VALUE);

        assertThatThrownBy(() -> bounded.calculate(ORIGIN, 1, 0, denseStock(50_000)))
                .isInstanceOf(InvalidBusinessOperationException.class)
                .hasMessageContaining("2500500002 edge pairs");
    }

    private static List<ShelterSnapshot> denseStock(int sheltersPerSide) {
        return IntStream.range(0, sheltersPerSide * 2)
                .mapToObj(i -> i < sheltersPerSide ? site(i, 0, 1, false).snapshot() : site(i, 1, 0, false).snapshot())
                .toList();
    }

    private BigDecimal unexpectedDistanceLookup(String origin, String destination) {
        throw new AssertionError("Oversized graphs must be rejected before distance lookups");
    }

    @Test
    void agreesWithExhaustiveSearchAcrossSeededSmallCases() {
        Random random = new Random(0x51E17E2);
        for (int scenario = 0; scenario < 150; scenario++) {
            List<Site> stock = new ArrayList<>();
            int sites = 2 + random.nextInt(3);
            for (int i = 1; i <= sites; i++) {
                int beds = random.nextInt(5);
                int blankets = random.nextInt(5);
                int reserved = random.nextInt(Math.min(beds, blankets) + 1);
                int held = random.nextInt(blankets - reserved + 1);
                stock.add(new Site(i, beds, blankets, reserved, held, random.nextInt(8) != 0,
                        random.nextInt(8) != 0, random.nextBoolean()));
            }
            int demand = 1 + random.nextInt(7);
            int wheelchair = random.nextInt(demand + 1);
            Result result = engine.calculate(ORIGIN, demand, wheelchair, stock.stream().map(Site::snapshot).toList());
            Score baseline = exhaustivelySolve(stock, demand, wheelchair, false);
            Score optimal = exhaustivelySolve(stock, demand, wheelchair, true);

            assertThat(result.baselinePeople()).as("baseline of scenario %d with %s", scenario, stock)
                    .isEqualTo(baseline.people());
            assertThat(score(result, stock)).as("optimized scenario %d with %s", scenario, stock).isEqualTo(optimal);
            verifyFeasible(result, stock, demand, wheelchair);
        }
    }

    private Result calculate(int people, int wheelchair, Site... stock) {
        return engine.calculate(ORIGIN, people, wheelchair, List.of(stock).stream().map(Site::snapshot).toList());
    }

    private static Score score(Result result) {
        return score(result, List.of());
    }

    private static Score score(Result result, List<Site> stock) {
        Set<UUID> eligibleIds = stock.stream()
                .filter(site -> site.water() && site.toilets())
                .map(site -> id(site.number()))
                .collect(java.util.stream.Collectors.toSet());
        int eligibleDonorBlankets = result.transfers().stream()
                .filter(transfer -> stock.isEmpty() || eligibleIds.contains(transfer.donorId()))
                .mapToInt(Transfer::blankets)
                .sum();
        return new Score(result.allocations().stream().mapToInt(AllocationEngine.Placement::people).sum(),
                result.allocations().stream().mapToInt(AllocationEngine.Placement::wheelchairUsers).sum(),
                result.transfers().stream().mapToInt(Transfer::blankets).sum(),
                eligibleDonorBlankets);
    }

    private static void verifyFeasible(Result result, List<Site> stock, int demand, int wheelchair) {
        Score score = score(result, stock);
        assertThat(score.people() - score.wheelchair()).isBetween(0, demand - wheelchair);
        assertThat(score.wheelchair()).isBetween(0, wheelchair);
        assertThat(result.transfers()).allSatisfy(transfer -> {
            assertThat(transfer.blankets()).isPositive();
            assertThat(transfer.donorId()).isNotEqualTo(transfer.recipientId());
        });

        for (Site site : stock) {
            int sent = result.transfers().stream().filter(t -> t.donorId().equals(id(site.number())))
                    .mapToInt(Transfer::blankets).sum();
            int received = result.transfers().stream().filter(t -> t.recipientId().equals(id(site.number())))
                    .mapToInt(Transfer::blankets).sum();
            int people = result.allocations().stream().filter(p -> p.shelterId().equals(id(site.number())))
                    .mapToInt(AllocationEngine.Placement::people).sum();
            int placedWheelchair = result.allocations().stream().filter(p -> p.shelterId().equals(id(site.number())))
                    .mapToInt(AllocationEngine.Placement::wheelchairUsers).sum();
            assertThat(sent).isBetween(0, Math.max(0, site.blankets() - site.beds() - site.held()));
            if (!site.water() || !site.toilets()) {
                assertThat(received + people).isZero();
                continue;
            }
            assertThat(received).isBetween(0, Math.max(0, site.beds() - site.blankets() + site.held()));
            assertThat(people).isBetween(0, Math.min(site.beds(), site.blankets() - site.held() - sent + received)
                    - site.reserved());
            if (!site.accessible()) {
                assertThat(placedWheelchair).isZero();
            }
        }
    }

    private static Score exhaustivelySolve(List<Site> stock, int demand, int wheelchair, boolean transfer) {
        List<Site> participating = stock.stream()
                .filter(site -> (site.water() && site.toilets()) || (site.blankets() - site.held() > site.beds()))
                .toList();
        List<int[]> routes = new ArrayList<>();
        int[] stockBalance = new int[participating.size()];
        for (int i = 0; i < participating.size(); i++) {
            Site donor = participating.get(i);
            stockBalance[i] = donor.blankets() - donor.held() - donor.reserved();
            for (int j = 0; transfer && j < participating.size(); j++) {
                Site recipient = participating.get(j);
                if (i != j && donor.blankets() - donor.held() > donor.beds()
                        && recipient.water() && recipient.toilets()
                        && recipient.blankets() - recipient.held() < recipient.beds()) {
                    routes.add(new int[]{i, j});
                }
            }
        }
        return enumerateTransfers(participating, routes, 0, stockBalance, demand - wheelchair, wheelchair, 0, 0);
    }

    private static Score enumerateTransfers(List<Site> sites, List<int[]> routes, int index, int[] stockBalance,
                                            int other, int wheelchair, int moved, int eligibleDonorBlankets) {
        if (index == routes.size()) {
            return enumeratePlacements(sites, stockBalance, 0, other, wheelchair, moved, eligibleDonorBlankets);
        }
        int donor = routes.get(index)[0];
        int recipient = routes.get(index)[1];
        int donorBeds = sites.get(donor).beds() - sites.get(donor).reserved();
        int recipientBeds = sites.get(recipient).beds() - sites.get(recipient).reserved();
        int limit = Math.min(stockBalance[donor] - donorBeds, recipientBeds - stockBalance[recipient]);
        int donorPenalty = sites.get(donor).water() && sites.get(donor).toilets() ? 1 : 0;
        Score best = new Score(0, 0, Integer.MAX_VALUE, Integer.MAX_VALUE);
        for (int units = 0; units <= limit; units++) {
            stockBalance[donor] -= units;
            stockBalance[recipient] += units;
            best = Score.best(best, enumerateTransfers(sites, routes, index + 1, stockBalance, other, wheelchair,
                    moved + units, eligibleDonorBlankets + units * donorPenalty));
            stockBalance[donor] += units;
            stockBalance[recipient] -= units;
        }
        return best;
    }

    private static Score enumeratePlacements(List<Site> sites, int[] stockBalance, int index, int other,
                                              int wheelchair, int moved, int eligibleDonorBlankets) {
        if (index == sites.size()) {
            return new Score(0, 0, moved, eligibleDonorBlankets);
        }
        Site site = sites.get(index);
        if (!site.water() || !site.toilets()) {
            return enumeratePlacements(sites, stockBalance, index + 1, other, wheelchair, moved, eligibleDonorBlankets);
        }
        int capacity = Math.min(site.beds() - site.reserved(), stockBalance[index]);
        Score best = new Score(0, 0, Integer.MAX_VALUE, Integer.MAX_VALUE);
        for (int w = 0; w <= Math.min(capacity, site.accessible() ? wheelchair : 0); w++) {
            for (int g = 0; g <= Math.min(capacity - w, other); g++) {
                Score tail = enumeratePlacements(sites, stockBalance, index + 1, other - g, wheelchair - w, moved,
                        eligibleDonorBlankets);
                best = Score.best(best, new Score(tail.people() + g + w, tail.wheelchair() + w, tail.transfers(),
                        tail.eligibleDonorBlankets()));
            }
        }
        return best;
    }

    private static Site site(int id, int beds, int blankets, boolean accessible) {
        return new Site(id, beds, blankets, 0, 0, true, true, accessible);
    }

    private static UUID id(int number) {
        return new UUID(0, number);
    }

    private record Site(int number, int beds, int blankets, int reserved, int held, boolean water, boolean toilets,
                        boolean accessible) {
        ShelterSnapshot snapshot() {
            int availableBeds = beds - reserved;
            int availableBlankets = blankets - reserved - held;
            return new ShelterSnapshot(AllocationEngineTests.id(number), "site-" + number, water, toilets, accessible,
                    availableBeds, availableBlankets, Math.min(availableBeds, availableBlankets),
                    Math.max(0, availableBlankets - availableBeds));
        }
    }

    private record Score(int people, int wheelchair, int transfers, int eligibleDonorBlankets) {
        private static final Comparator<Score> PREFERENCE = Comparator.comparingInt(Score::people)
                .thenComparingInt(Score::wheelchair)
                .thenComparing(Comparator.comparingInt(Score::transfers).reversed())
                .thenComparing(Comparator.comparingInt(Score::eligibleDonorBlankets).reversed());

        static Score best(Score a, Score b) {
            return PREFERENCE.compare(a, b) >= 0 ? a : b;
        }
    }
}
