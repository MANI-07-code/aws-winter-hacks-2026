package com.mani.sheltertrust.allocation;

import java.util.ArrayList;
import java.util.List;

final class MinimumCostFlow {
    private final List<List<Edge>> adjacency;

    MinimumCostFlow(int nodeCount) {
        adjacency = new ArrayList<>(nodeCount);
        for (int i = 0; i < nodeCount; i++) {
            adjacency.add(new ArrayList<>());
        }
    }

    Edge connect(int from, int to, int capacity, Cost cost) {
        Edge forward = new Edge(to, capacity, cost);
        Edge reverse = new Edge(from, 0, cost.negate());
        forward.reverse = reverse;
        reverse.reverse = forward;
        adjacency.get(from).add(forward);
        adjacency.get(to).add(reverse);
        return forward;
    }

    // Residual edges let a later path revise an earlier placement or transfer.
    void maximize(int source, int sink, int limit) {
        int sent = 0;
        while (sent < limit) {
            Edge[] path = shortestPath(source);
            if (path[sink] == null) {
                return;
            }

            int amount = limit - sent;
            for (int node = sink; node != source; node = path[node].reverse.to) {
                amount = Math.min(amount, path[node].remaining);
            }
            for (int node = sink; node != source; node = path[node].reverse.to) {
                path[node].remaining -= amount;
                path[node].reverse.remaining += amount;
            }
            sent += amount;
        }
    }

    private Edge[] shortestPath(int source) {
        int size = adjacency.size();
        Cost[] distances = new Cost[size];
        Edge[] path = new Edge[size];
        distances[source] = Cost.ZERO;

        // Reverse edges can have negative costs, so use Bellman-Ford.
        for (int pass = 1; pass < size; pass++) {
            boolean changed = false;
            for (int from = 0; from < size; from++) {
                if (distances[from] == null) {
                    continue;
                }
                for (Edge edge : adjacency.get(from)) {
                    if (edge.remaining == 0) {
                        continue;
                    }
                    Cost candidate = distances[from].add(edge.cost);
                    if (distances[edge.to] == null || candidate.compareTo(distances[edge.to]) < 0) {
                        distances[edge.to] = candidate;
                        path[edge.to] = edge;
                        changed = true;
                    }
                }
            }
            if (!changed) {
                break;
            }
        }
        return path;
    }

    static final class Edge {
        private final int to;
        private final Cost cost;
        private int remaining;
        private Edge reverse;

        private Edge(int to, int remaining, Cost cost) {
            this.to = to;
            this.remaining = remaining;
            this.cost = cost;
        }

        int flow() {
            return reverse.remaining;
        }
    }

    // Per unit, compare in priority order without weighted scores or large multipliers.
    record Cost(long otherPeople, long blanketsMoved, long eligibleDonorBlankets, long personDistance,
                long transferDistance) implements Comparable<Cost> {
        static final Cost ZERO = new Cost(0, 0, 0, 0, 0);

        Cost add(Cost other) {
            return new Cost(otherPeople + other.otherPeople, blanketsMoved + other.blanketsMoved,
                    eligibleDonorBlankets + other.eligibleDonorBlankets, personDistance + other.personDistance,
                    transferDistance + other.transferDistance);
        }

        Cost negate() {
            return new Cost(-otherPeople, -blanketsMoved, -eligibleDonorBlankets, -personDistance,
                    -transferDistance);
        }

        @Override
        public int compareTo(Cost other) {
            int people = Long.compare(otherPeople, other.otherPeople);
            if (people != 0) {
                return people;
            }
            int transfers = Long.compare(blanketsMoved, other.blanketsMoved);
            if (transfers != 0) {
                return transfers;
            }
            int donorPreference = Long.compare(eligibleDonorBlankets, other.eligibleDonorBlankets);
            if (donorPreference != 0) {
                return donorPreference;
            }
            int placements = Long.compare(personDistance, other.personDistance);
            return placements != 0 ? placements : Long.compare(transferDistance, other.transferDistance);
        }
    }
}
