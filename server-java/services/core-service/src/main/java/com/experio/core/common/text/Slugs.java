package com.experio.core.common.text;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Turns human-entered names into URL-friendly, de-duplication keys.
 * <p>
 * "Société Générale " -> "societe-generale", "Google  India" -> "google-india".
 */
public final class Slugs {

    private static final Pattern DIACRITICS = Pattern.compile("\\p{M}+");
    private static final Pattern NON_ALPHANUMERIC = Pattern.compile("[^a-z0-9]+");
    private static final Pattern EDGE_HYPHENS = Pattern.compile("(^-+)|(-+$)");

    private Slugs() {
    }

    public static String of(String text) {
        if (text == null) {
            throw new IllegalArgumentException("Cannot create a slug from null");
        }
        String withoutAccents = DIACRITICS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD)).replaceAll("");
        String hyphenated = NON_ALPHANUMERIC.matcher(withoutAccents.toLowerCase(Locale.ROOT)).replaceAll("-");
        String slug = EDGE_HYPHENS.matcher(hyphenated).replaceAll("");
        if (slug.isEmpty()) {
            throw new IllegalArgumentException("Text contains no letters or digits: '" + text + "'");
        }
        return slug;
    }

    /** Trims and collapses inner whitespace, for storing a clean display name. */
    public static String cleanDisplayName(String text) {
        return text == null ? null : text.trim().replaceAll("\\s+", " ");
    }
}
