package com.experio.core.post.feed;

import com.experio.core.common.pagination.CursorPage;
import com.experio.core.common.security.CurrentUser;
import com.experio.core.common.text.Slugs;
import com.experio.core.common.text.TextLists;
import com.experio.core.post.PostType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

@Service
public class PostFeedService {

    static final int DEFAULT_LIMIT = 20;

    private final PostFeedRepository postFeedRepository;

    public PostFeedService(PostFeedRepository postFeedRepository) {
        this.postFeedRepository = postFeedRepository;
    }

    /**
     * Keyset-paginated feed. Fetches one row more than requested: if it exists there is a next
     * page, and the cursor points at the last row actually returned.
     */
    @Transactional(readOnly = true)
    public CursorPage<PostSummary> list(PostFeedQuery query, CurrentUser viewer) {
        PostSort sort = PostSort.parse(query.sort());
        PostCursor after = isBlank(query.cursor()) ? null : PostCursor.decode(query.cursor().trim(), sort);
        int limit = query.limit() == null ? DEFAULT_LIMIT : query.limit();

        // Listing someone's posts must not reveal which anonymous posts are theirs
        boolean includeAnonymous = query.author() == null
                || (viewer != null && query.author().equals(viewer.id()));

        PostFeedCriteria criteria = new PostFeedCriteria(
                sort,
                isBlank(query.q()) ? null : query.q().trim(),
                TextLists.clean(query.company()).stream()
                        .filter(name -> name.chars().anyMatch(Character::isLetterOrDigit)) // "!!!" has no slug
                        .map(Slugs::of).distinct().toList(),
                TextLists.clean(query.role()).stream().map(role -> role.toLowerCase(Locale.ROOT)).distinct().toList(),
                query.type() == null ? List.of() : query.type().stream().map(PostType::name).distinct().toList(),
                TextLists.clean(query.technology()),
                query.minRating(),
                query.author(),
                includeAnonymous,
                viewer == null ? null : viewer.id(),
                null,
                after,
                limit + 1);

        return page(criteria, limit, viewer);
    }

    /** The caller's bookmarked posts, newest post first, with the same cursor mechanics as the feed. */
    @Transactional(readOnly = true)
    public CursorPage<PostSummary> bookmarks(CurrentUser user, Integer requestedLimit, String cursor) {
        PostSort sort = PostSort.NEW;
        int limit = requestedLimit == null ? DEFAULT_LIMIT : requestedLimit;
        PostFeedCriteria criteria = new PostFeedCriteria(
                sort, null, List.of(), List.of(), List.of(), List.of(), null, null, true,
                user.id(), user.id(),
                isBlank(cursor) ? null : PostCursor.decode(cursor.trim(), sort),
                limit + 1);
        return page(criteria, limit, user);
    }

    private CursorPage<PostSummary> page(PostFeedCriteria criteria, int limit, CurrentUser viewer) {
        List<PostFeedRow> rows = postFeedRepository.find(criteria);
        boolean hasNextPage = rows.size() > limit;
        List<PostFeedRow> page = hasNextPage ? rows.subList(0, limit) : rows;

        String nextCursor = hasNextPage ? PostCursor.after(criteria.sort(), page.getLast()).encode() : null;
        return new CursorPage<>(page.stream().map(row -> PostSummary.from(row, viewer)).toList(), nextCursor);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
