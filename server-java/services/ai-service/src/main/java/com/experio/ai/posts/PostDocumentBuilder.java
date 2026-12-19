package com.experio.ai.posts;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Turns a post into the text that gets embedded.
 * <p>
 * An embedding captures what a text is ABOUT, so the text is a labelled summary ("Company: ...",
 * "Technologies: ...") rather than raw HTML or JSON: labels give the model context, and noise
 * (markup, ids, salary figures) would only blur the vector. The format follows the Node version, so
 * search quality and the tuned similarity thresholds carry over.
 * <p>
 * Order matters: the most telling fields come first and the free-text body comes last, because the
 * embedding model only reads a limited number of tokens and silently cuts off the rest.
 */
final class PostDocumentBuilder {

    /**
     * gemini-embedding-001 reads at most 2048 tokens. At roughly 4 characters per English token this
     * leaves headroom; the body is cut first.
     */
    static final int MAX_CHARS = 6_000;

    private PostDocumentBuilder() {
    }

    static String build(PostSnapshot post) {
        List<String> parts = new ArrayList<>();
        parts.add("Entity Type: " + ("DISCUSSION".equals(post.postType()) ? "Discussion" : "Interview Experience"));
        add(parts, "Title", post.title());
        add(parts, "Company", post.company());
        add(parts, "Role", post.role());
        add(parts, "Result", humanize(post.interviewResult()));
        add(parts, "Domain", post.domain());
        add(parts, "Hiring Type", humanize(post.hiringType()));
        add(parts, "Interview Mode", humanize(post.interviewMode()));
        add(parts, "Difficulty", humanize(post.difficulty()));
        add(parts, "Technologies", String.join(", ", post.technologies()));
        add(parts, "DSA Topics", String.join(", ", post.dsaTopics()));
        add(parts, "Core Subjects", String.join(", ", post.coreSubjects()));

        if (!post.rounds().isEmpty()) {
            parts.add("Rounds Overview:");
            for (int i = 0; i < post.rounds().size(); i++) {
                parts.add(round(i + 1, post.rounds().get(i)));
            }
        }

        add(parts, "Preparation Duration", post.preparationDuration());
        add(parts, "Preparation Resources", post.preparationResources());
        add(parts, "Preparation Tips & Advice", post.overallTips());
        add(parts, "Experience", post.contentText());

        String document = String.join("\n", parts);
        if (document.length() <= MAX_CHARS) {
            return document;
        }
        // Never cut an emoji (or any surrogate pair) in half
        int end = Character.isHighSurrogate(document.charAt(MAX_CHARS - 1)) ? MAX_CHARS - 1 : MAX_CHARS;
        return document.substring(0, end);
    }

    private static String round(int number, PostSnapshot.Round round) {
        String type = round.roundType() == null ? "Technical" : humanize(round.roundType());
        StringBuilder line = new StringBuilder("- Round ").append(number).append(" (").append(type).append("):");
        if (!round.topicsCovered().isEmpty()) {
            line.append(" Topics Covered: ").append(String.join(", ", round.topicsCovered())).append('.');
        }
        if (!round.questionsAsked().isEmpty()) {
            line.append(" Questions: ").append(String.join("; ", round.questionsAsked())).append('.');
        }
        if (hasText(round.experienceAndTips())) {
            line.append(" Details: ").append(round.experienceAndTips().strip());
        }
        return line.toString();
    }

    private static void add(List<String> parts, String label, String value) {
        if (hasText(value)) {
            parts.add(label + ": " + value.strip());
        }
    }

    /** "TECHNICAL_INTERVIEW" -> "Technical Interview": closer to how people write their queries. */
    static String humanize(String constant) {
        if (!hasText(constant)) {
            return null;
        }
        StringBuilder result = new StringBuilder();
        for (String word : constant.toLowerCase(Locale.ROOT).split("_")) {
            if (!word.isEmpty()) {
                if (!result.isEmpty()) {
                    result.append(' ');
                }
                result.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
            }
        }
        return result.toString();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
