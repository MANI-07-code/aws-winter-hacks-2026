package com.mani.sheltertrust.extraction;

import com.mani.sheltertrust.dto.response.AssistanceExtractionDraft;
import com.mani.sheltertrust.dto.response.AssistanceExtractionDraft.Clarification;
import com.mani.sheltertrust.dto.response.AssistanceExtractionDraft.Reason;
import com.mani.sheltertrust.extraction.ExtractionEvidence.CountField;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.mani.sheltertrust.dto.response.AssistanceExtractionDraft.Reason.*;
import static com.mani.sheltertrust.extraction.ExtractionEvidence.CountField.*;

@Service
public class AssistanceExtractionService {
    private static final int MAX_PEOPLE = 1_000_000;
    private final ExtractionProvider provider;
    private final ExtractionRateLimiter limiter;

    AssistanceExtractionService(ExtractionProvider provider, ExtractionRateLimiter limiter) {
        this.provider = provider;
        this.limiter = limiter;
    }

    public AssistanceExtractionDraft extract(UUID actor, String description) {
        if (ExtractionEvidence.containsInstructions(description)) {
            throw new ExtractionFailure(ExtractionFailure.Kind.AI_UNTRUSTED_INPUT,
                    "Describe the assistance needs directly or enter the request manually.");
        }
        return limiter.call(actor, () -> validate(description, provider.extract(description)));
    }

    private AssistanceExtractionDraft validate(String description, ExtractionProvider.Evidence evidence) {
        Map<String, Reason> issues = new LinkedHashMap<>();
        Integer total = count(TOTAL, evidence.totalPeople(), description, evidence, issues);
        Integer elderly = withinTotal(ELDERLY, count(ELDERLY, evidence.elderlyCount(), description, evidence, issues),
                total, issues);
        Integer wheelchair = withinTotal(WHEELCHAIR,
                count(WHEELCHAIR, evidence.wheelchairUsers(), description, evidence, issues), total, issues);
        String location = location(description, evidence, issues);
        return new AssistanceExtractionDraft(total, elderly, wheelchair, location, List.copyOf(issues.keySet()),
                issues.entrySet().stream().map(issue -> new Clarification(issue.getKey(), issue.getValue())).toList(),
                true, provider.source());
    }

    private static Integer count(CountField field, String span, String description, ExtractionProvider.Evidence evidence,
                                 Map<String, Reason> issues) {
        String name = field.apiName();
        if (evidence.ambiguousFields().contains(name) || field.ambiguous(description)) {
            issues.put(name, AMBIGUOUS);
            return null;
        }
        if (span == null) {
            issues.put(name, MISSING);
            return null;
        }
        Integer value = field.groundedValue(description, span);
        if (value == null) {
            issues.put(name, UNVERIFIED);
            return null;
        }
        if (value < (field == TOTAL ? 1 : 0) || value > MAX_PEOPLE) {
            issues.put(name, OUT_OF_RANGE);
            return null;
        }
        return value;
    }

    private static Integer withinTotal(CountField field, Integer count, Integer total, Map<String, Reason> issues) {
        if (count != null && total != null && count > total) {
            issues.put(field.apiName(), EXCEEDS_TOTAL);
            return null;
        }
        return count;
    }

    private static String location(String description, ExtractionProvider.Evidence evidence, Map<String, Reason> issues) {
        if (evidence.ambiguousFields().contains("location") || ExtractionEvidence.siteMatches(description).size() > 1) {
            issues.put("location", AMBIGUOUS);
            return null;
        }
        String site = evidence.location();
        if (site == null || ExtractionEvidence.missingSite(site)) {
            issues.put("location", MISSING);
            return null;
        }
        if (ExtractionEvidence.uncertainSite(site)) {
            issues.put("location", AMBIGUOUS);
            return null;
        }
        if (site.length() > 500 || !description.contains(site) || site.codePoints().anyMatch(Character::isISOControl)) {
            issues.put("location", UNVERIFIED);
            return null;
        }
        return site.strip();
    }
}
