package com.mani.sheltertrust.dto.response;

import java.util.List;

public record AssistanceExtractionDraft(Integer totalPeople, Integer elderlyCount, Integer wheelchairUsers,
                                        String location, List<String> missingFields, List<Clarification> clarifications,
                                        boolean requiresReview, Provider provider) {
    public enum Provider { MOCK, BEDROCK }

    public record Clarification(String field, Reason code) { }

    public enum Reason { MISSING, AMBIGUOUS, OUT_OF_RANGE, EXCEEDS_TOTAL, UNVERIFIED }
}
