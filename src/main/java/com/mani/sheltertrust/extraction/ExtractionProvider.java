package com.mani.sheltertrust.extraction;

import com.mani.sheltertrust.dto.response.AssistanceExtractionDraft.Provider;

import java.util.Set;

interface ExtractionProvider {
    Provider source();

    Evidence extract(String description);

    record Evidence(String totalPeople, String elderlyCount, String wheelchairUsers, String location,
                    Set<String> ambiguousFields) { }
}
