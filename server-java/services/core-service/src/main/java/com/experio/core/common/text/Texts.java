package com.experio.core.common.text;

public final class Texts {

    private Texts() {
    }

    /** {@code "  Pune "} becomes {@code "Pune"}; {@code null}, {@code ""} and {@code "   "} become {@code null}. */
    public static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
