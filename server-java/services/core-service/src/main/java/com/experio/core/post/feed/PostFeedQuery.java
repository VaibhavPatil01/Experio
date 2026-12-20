package com.experio.core.post.feed;

import com.experio.core.post.PostType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/**
 * Query parameters of GET /api/v1/posts. Lists accept "a,b" or repeated parameters.
 * Every value ends up as a bind parameter; nothing here is ever concatenated into SQL.
 */
public record PostFeedQuery(
        @Pattern(regexp = "(?i)new|old|top", message = "must be one of: new, old, top") String sort,
        @Size(max = 200) String q,
        @Size(max = 10) List<@Size(max = 150) String> company,
        @Size(max = 10) List<@Size(max = 150) String> role,
        @Size(max = 4) List<PostType> type,
        @Size(max = 10) List<@Size(max = 50) String> technology,
        @Min(1) @Max(5) Integer minRating,
        UUID author,
        @Min(1) @Max(50) Integer limit,
        @Size(max = 300) String cursor
) {
}
