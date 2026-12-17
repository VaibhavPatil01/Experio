package com.experio.core.post.feed;

import java.util.List;
import java.util.UUID;

/** Normalized, validated filters handed from the service to the SQL layer. Empty list = no filter. */
record PostFeedCriteria(
        PostSort sort,
        String text,
        List<String> companySlugs,
        List<String> rolesLowerCase,
        List<String> postTypes,
        List<String> technologies,
        Integer minRating,
        UUID authorId,
        boolean includeAnonymous,
        PostCursor after,
        int fetchSize
) {
}
