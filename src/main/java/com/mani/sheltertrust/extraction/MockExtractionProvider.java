package com.mani.sheltertrust.extraction;

import com.mani.sheltertrust.dto.response.AssistanceExtractionDraft.Provider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Set;

import static com.mani.sheltertrust.extraction.ExtractionEvidence.CountField.*;

@Component
@ConditionalOnProperty(name = "sheltertrust.ai.provider", havingValue = "mock", matchIfMissing = true)
final class MockExtractionProvider implements ExtractionProvider {
    @Override
    public Provider source() {
        return Provider.MOCK;
    }

    @Override
    public Evidence extract(String description) {
        Set<String> ambiguous = ExtractionEvidence.siteMatches(description).size() > 1
                ? Set.of("location") : Set.of();
        return new Evidence(TOTAL.firstSpan(description), ELDERLY.firstSpan(description),
                WHEELCHAIR.firstSpan(description), ExtractionEvidence.firstSite(description), ambiguous);
    }
}
