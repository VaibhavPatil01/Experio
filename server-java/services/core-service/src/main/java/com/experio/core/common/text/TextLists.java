package com.experio.core.common.text;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public final class TextLists {

    private TextLists() {
    }

    /**
     * Trims entries, drops blanks and removes duplicates while keeping the user's order.
     * Never returns null, so array columns always hold at least an empty array.
     */
    public static List<String> clean(List<String> values) {
        if (values == null) {
            return new ArrayList<>();
        }
        Set<String> unique = new LinkedHashSet<>();
        values.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .forEach(unique::add);
        return new ArrayList<>(unique);
    }
}
