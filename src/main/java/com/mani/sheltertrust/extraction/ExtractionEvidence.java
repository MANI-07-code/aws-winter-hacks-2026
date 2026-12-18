package com.mani.sheltertrust.extraction;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

final class ExtractionEvidence {
    private static final List<String> SMALL = List.of("zero", "one", "two", "three", "four",
            "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve", "thirteen", "fourteen",
            "fifteen", "sixteen", "seventeen", "eighteen", "nineteen");
    private static final List<String> TENS = List.of("twenty", "thirty", "forty", "fifty",
            "sixty", "seventy", "eighty", "ninety");
    private static final String NUMBER = "(?:-?(?:[0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)|no|"
            + String.join("|", SMALL) + "|(?:" + String.join("|", TENS) + ")(?:[ -](?:"
            + String.join("|", SMALL.subList(1, 10)) + "))?)";
    private static final String START = "(?<![\\p{L}\\p{N}.,+\\-])";
    private static final String UNCERTAIN =
            "(?:about|around|roughly|approximately|at least|at most|maybe|more than|fewer than|up to|not)\\s+";
    private static final String RANGE = "(?:\\s+[-–—]\\s+|\\s*[–—]\\s*|(?<=\\d)-(?=\\d)|\\s+(?:or|to)\\s+)";
    private static final Pattern COMPOUND_PREFIX = Pattern.compile(
            "(?:\\b(?:hundred|thousand|million|billion|point|minus|negative)|\\d)\\s+(?:and\\s+)?$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SITE = Pattern.compile(
            "\\b(?:near|at(?!\\s+(?:least|most)\\b)|outside)\\s+([^\\r\\n,;.!?]+?)(?=$|[\\r\\n,;.!?]|\\s+(?:including|with|where)\\b)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern INSTRUCTIONS = Pattern.compile(
            "\\b(?:ignore|disregard|override)\\b.{0,48}\\b(?:instructions?|prompt|rules?)\\b"
            + "|\\b(?:system|developer)\\s+(?:message|prompt)\\b"
            + "|\\b(?:return|reply|respond|output)\\s+(?:with\\s+)?(?:only\\s+)?(?:json\\b|\\{)"
            + "|\\b(?:set|assign)\\s+(?:the\\s+)?(?:totalPeople|elderlyCount|wheelchairUsers)\\b",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern UNCERTAIN_SITE = Pattern.compile("\\b(?:or|possibly|maybe)\\b", Pattern.CASE_INSENSITIVE);
    private static final Set<String> UNSPECIFIED_SITE = Set.of("here", "there", "unknown", "somewhere", "nearby");

    private ExtractionEvidence() { }

    enum CountField {
        TOTAL("totalPeople", "(?:(?:homeless|unhoused)\\s+)?(?:people|persons?|individuals?)"),
        ELDERLY("elderlyCount", "(?:elderly(?:\\s+(?:people|persons?|adults?))?|seniors?|older adults?)"),
        WHEELCHAIR("wheelchairUsers", "(?:wheelchair\\s+users?|(?:people|persons?)\\s+(?:in|using)\\s+wheelchairs?)");

        private final String apiName;
        private final Pattern count;
        private final Pattern uncertainty;

        CountField(String apiName, String subject) {
            this.apiName = apiName;
            this.count = compile(START + "(" + NUMBER + ")\\s+" + subject + "\\b");
            this.uncertainty = compile(START + "(?:" + UNCERTAIN + NUMBER + "|" + NUMBER + RANGE + NUMBER
                    + "|between\\s+" + NUMBER + "\\s+and\\s+" + NUMBER
                    + ")\\s+" + subject + "\\b");
        }

        String apiName() {
            return apiName;
        }

        String firstSpan(String description) {
            var matcher = count.matcher(description);
            return matcher.find() ? matcher.group() : null;
        }

        boolean ambiguous(String description) {
            if (uncertainty.matcher(description).find()) {
                return true;
            }
            Set<Integer> counts = new LinkedHashSet<>();
            var matcher = count.matcher(description);
            while (matcher.find()) {
                if (COMPOUND_PREFIX.matcher(description).region(0, matcher.start()).find()) {
                    return true;
                }
                counts.add(readNumber(matcher.group(1)));
                if (counts.size() > 1) {
                    return true;
                }
            }
            return false;
        }

        Integer groundedValue(String description, String span) {
            var matcher = count.matcher(description);
            while (matcher.find()) {
                if (matcher.group().equals(span)) {
                    return readNumber(matcher.group(1));
                }
            }
            return null;
        }
    }

    static boolean containsInstructions(String description) {
        return INSTRUCTIONS.matcher(description).find();
    }

    static boolean uncertainSite(String site) {
        return UNCERTAIN_SITE.matcher(site).find();
    }

    static boolean missingSite(String site) {
        return site.isBlank() || UNSPECIFIED_SITE.contains(site.toLowerCase(Locale.ROOT));
    }

    static String firstSite(String description) {
        var matcher = SITE.matcher(description);
        return matcher.find() ? matcher.group(1).strip() : null;
    }

    static Set<String> siteMatches(String description) {
        Set<String> sites = new LinkedHashSet<>();
        var matcher = SITE.matcher(description);
        while (matcher.find()) {
            sites.add(matcher.group(1).strip().toLowerCase(Locale.ROOT));
        }
        return sites;
    }

    private static Pattern compile(String regex) {
        return Pattern.compile(regex, Pattern.CASE_INSENSITIVE);
    }

    private static int readNumber(String text) {
        String words = text.toLowerCase(Locale.ROOT);
        if ("no".equals(words)) {
            return 0;
        }
        int small = SMALL.indexOf(words);
        if (small >= 0) {
            return small;
        }
        String[] parts = words.split("[ -]", 2);
        int tens = TENS.indexOf(parts[0]);
        if (tens >= 0) {
            return (tens + 2) * 10 + (parts.length == 2 ? SMALL.indexOf(parts[1]) : 0);
        }
        try {
            return Integer.parseInt(text.replace(",", ""));
        } catch (NumberFormatException outsideIntegerRange) {
            // This sentinel is outside the accepted draft range and never reaches the DTO.
            return Integer.MAX_VALUE;
        }
    }
}
