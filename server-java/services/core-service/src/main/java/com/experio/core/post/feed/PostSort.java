package com.experio.core.post.feed;

import java.util.Locale;

/**
 * Feed orderings. Each one carries fixed SQL fragments, so no user input is ever concatenated into SQL.
 * <p>
 * The keyset condition must use exactly the same columns and direction as the ORDER BY, and the
 * last column (id) is a unique tie-breaker so two posts created in the same microsecond never
 * get skipped or repeated between pages. Each ordering is backed by an index from V5.
 */
public enum PostSort {

    NEW("p.created_at DESC, p.id DESC",
            "(p.created_at, p.id) < (:cursorCreatedAt, :cursorId)"),

    OLD("p.created_at ASC, p.id ASC",
            "(p.created_at, p.id) > (:cursorCreatedAt, :cursorId)"),

    TOP("p.score DESC, p.created_at DESC, p.id DESC",
            "(p.score, p.created_at, p.id) < (:cursorScore, :cursorCreatedAt, :cursorId)");

    final String orderBy;
    final String keysetCondition;

    PostSort(String orderBy, String keysetCondition) {
        this.orderBy = orderBy;
        this.keysetCondition = keysetCondition;
    }

    /** Case-insensitive; defaults to NEW. Input is pre-validated by {@link PostFeedQuery}. */
    static PostSort parse(String value) {
        return value == null || value.isBlank() ? NEW : valueOf(value.trim().toUpperCase(Locale.ROOT));
    }
}
