package com.experio.ai.text;

import java.util.List;
import java.util.Locale;

/** Helpers for building the labelled texts that get embedded ("Company: ...", "Skills: ..."). */
public final class EmbeddingText {

    /**
     * gemini-embedding-001 reads at most 2048 tokens and silently cuts off the rest. At roughly 4
     * characters per English token this leaves headroom.
     */
    public static final int MAX_CHARS = 6_000;

    private EmbeddingText() {
    }

    /** Adds "label: value" when there is a value; empty fields add no noise to the embedding. */
    public static void add(List<String> lines, String label, String value) {
        if (hasText(value)) {
            lines.add(label + ": " + value.strip());
        }
    }

    public static void add(List<String> lines, String label, List<String> values) {
        if (!values.isEmpty()) {
            lines.add(label + ": " + String.join(", ", values));
        }
    }

    /** Joins the lines and cuts at {@link #MAX_CHARS}, never in the middle of an emoji (surrogate pair). */
    public static String join(List<String> lines) {
        String text = String.join("\n", lines);
        if (text.length() <= MAX_CHARS) {
            return text;
        }
        int end = Character.isHighSurrogate(text.charAt(MAX_CHARS - 1)) ? MAX_CHARS - 1 : MAX_CHARS;
        return text.substring(0, end);
    }

    /** "TECHNICAL_INTERVIEW" -> "Technical Interview": closer to how people write their queries. */
    public static String humanize(String constant) {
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

    public static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
