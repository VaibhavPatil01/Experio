package com.experio.ai.resume;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The structured result of one analysis. This record is also the contract with the model: Spring AI
 * turns it into a JSON schema, and Gemini is constrained to answer in exactly that shape (structured
 * output), so the frontend gets fields, not free text to parse.
 * <p>
 * A model can still answer nonsense inside a valid shape, so {@link #sanitized} enforces what the
 * schema cannot: scores within 0 - 100, source numbers that were really given, and rewrites only of
 * sentences that really are in the resume.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ResumeReport(
        @JsonPropertyDescription("2-4 sentences: how well the resume fits the target, and the single most important change")
        String summary,
        Scores scores,
        @JsonPropertyDescription("What the resume already does well for this target, most important first")
        List<String> strengths,
        @JsonPropertyDescription("Skills the target needs that are missing or only weakly shown in the resume")
        List<SkillGap> skillGaps,
        @JsonPropertyDescription("Concrete improvements, highest impact first")
        List<Recommendation> recommendations,
        @JsonPropertyDescription("Better versions of existing resume sentences; 'original' must be copied exactly from the resume")
        List<Rewrite> rewrites,
        @JsonPropertyDescription("Problems an applicant tracking system (ATS) would have: missing section headings, garbled text, tables, etc.")
        List<String> atsIssues
) {

    static final int MAX_ITEMS = 10;

    public record Scores(
            @JsonPropertyDescription("0-100") int overall,
            @JsonPropertyDescription("0-100, fit for the target role and company") int roleFit,
            @JsonPropertyDescription("0-100, strength of the technical skills shown") int technicalSkills,
            @JsonPropertyDescription("0-100, measurable impact of the experience and projects") int impact,
            @JsonPropertyDescription("0-100, how well an ATS can parse it") int atsReadiness
    ) {
        Scores clamped() {
            return new Scores(clamp(overall), clamp(roleFit), clamp(technicalSkills), clamp(impact), clamp(atsReadiness));
        }

        private static int clamp(int score) {
            return Math.max(0, Math.min(100, score));
        }
    }

    public enum GapLevel { MISSING, WEAK }

    public record SkillGap(String skill, GapLevel level, @JsonPropertyDescription("Why it matters for the target") String note) {
    }

    public enum Priority { HIGH, MEDIUM, LOW }

    /** Where the advice comes from, so the reader can judge it. */
    public enum Basis { RESUME, JOB_DESCRIPTION, PLATFORM, GENERAL }

    public record Recommendation(
            Priority priority,
            String title,
            @JsonPropertyDescription("What is wrong or missing, quoting the resume where possible")
            String problem,
            @JsonPropertyDescription("Exactly what to do. Never invent experience, employers or numbers")
            String suggestion,
            Basis basis,
            @JsonPropertyDescription("Numbers of the <source> interview experiences this is based on; empty if none")
            List<Integer> sources
    ) {
    }

    public record Rewrite(String original, String improved, String reason) {
    }

    /**
     * @param sourceCount how many sources were in the prompt (valid numbers are 1..sourceCount)
     * @param resumeText  the resume as sent to the model
     * @throws InvalidReportException when the report is unusable (no summary or no scores)
     */
    ResumeReport sanitized(int sourceCount, String resumeText) {
        if (summary == null || summary.isBlank() || scores == null) {
            throw new InvalidReportException("The report has no summary or no scores");
        }
        List<Recommendation> cleanRecommendations = new ArrayList<>();
        for (Recommendation r : nonNull(recommendations)) {
            if (r == null || r.title() == null || r.suggestion() == null) {
                continue;
            }
            List<Integer> validSources = nonNull(r.sources()).stream()
                    .filter(n -> n != null && n >= 1 && n <= sourceCount)
                    .distinct()
                    .toList();
            // "Based on platform data" without any real source is not based on platform data
            Basis basis = r.basis() == Basis.PLATFORM && validSources.isEmpty() ? Basis.GENERAL : r.basis();
            cleanRecommendations.add(new Recommendation(r.priority() == null ? Priority.MEDIUM : r.priority(),
                    r.title(), r.problem(), r.suggestion(), basis == null ? Basis.GENERAL : basis, validSources));
        }

        String haystack = comparable(resumeText);
        List<Rewrite> cleanRewrites = nonNull(rewrites).stream()
                .filter(r -> r != null && r.original() != null && r.improved() != null)
                // A "rewrite" of a sentence that is not in the resume is the model inventing experience
                .filter(r -> {
                    String original = comparable(r.original());
                    return !original.isEmpty() && haystack.contains(original);
                })
                .limit(MAX_ITEMS)
                .toList();

        return new ResumeReport(summary.strip(), scores.clamped(), firstItems(strengths), nonNull(skillGaps).stream()
                .filter(g -> g != null && g.skill() != null).limit(MAX_ITEMS).toList(),
                cleanRecommendations.stream().limit(MAX_ITEMS).toList(), cleanRewrites, firstItems(atsIssues));
    }

    /** All source numbers the report relies on, in first-use order. */
    Set<Integer> citedSources() {
        Set<Integer> numbers = new LinkedHashSet<>();
        nonNull(recommendations).forEach(r -> numbers.addAll(r.sources()));
        return numbers;
    }

    /** Case, whitespace and bullet characters differ between PDF text and what the model quotes. */
    private static String comparable(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("[•▪●◦\\-–—*]", " ").replaceAll("\\s+", " ").strip();
    }

    private static List<String> firstItems(List<String> items) {
        return nonNull(items).stream().filter(s -> s != null && !s.isBlank()).limit(MAX_ITEMS).toList();
    }

    private static <T> List<T> nonNull(List<T> list) {
        return list == null ? List.of() : list;
    }

    static class InvalidReportException extends RuntimeException {
        InvalidReportException(String message) {
            super(message);
        }

        InvalidReportException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
