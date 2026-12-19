package com.experio.core.post.feed;

import com.experio.core.common.pagination.CursorPage;
import com.experio.core.common.security.CurrentUser;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * "My bookmarks". Lives with the feed because it is the same query with one extra JOIN.
 * <p>
 * No class-level {@code @Validated}: Spring MVC (6.1+) validates the {@code @Min/@Max} parameters itself
 * and answers 400. Adding {@code @Validated} would switch to AOP validation, whose
 * ConstraintViolationException would surface as a 500.
 */
@RestController
@RequestMapping("/api/{version}/users/me/bookmarks")
class BookmarkController {

    private final PostFeedService postFeedService;

    BookmarkController(PostFeedService postFeedService) {
        this.postFeedService = postFeedService;
    }

    @GetMapping(version = "1")
    CursorPage<PostSummary> myBookmarks(@AuthenticationPrincipal Jwt jwt,
                                        @RequestParam(required = false) @Min(1) @Max(50) Integer limit,
                                        @RequestParam(required = false) @Size(max = 300) String cursor) {
        return postFeedService.bookmarks(CurrentUser.from(jwt), limit, cursor);
    }
}
