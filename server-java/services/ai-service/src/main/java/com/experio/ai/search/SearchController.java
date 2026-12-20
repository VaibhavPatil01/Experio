package com.experio.ai.search;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Semantic search, "similar posts" and personal recommendations.
 * <p>
 * Search and similar posts are public, like the post feed. Recommendations need a token: they are
 * for "me", and the user always comes from the verified token, never from the request.
 */
@RestController
@RequestMapping("/api/{version}/ai")
class SearchController {

    private static final int DEFAULT_LIMIT = 10;

    private final PostSearchService searchService;

    SearchController(PostSearchService searchService) {
        this.searchService = searchService;
    }

    /** Short queries only: an embedding of a whole essay is slow, costly and rarely what a search box needs. */
    @GetMapping(path = "/search", version = "1")
    PostMatches search(@RequestParam @NotBlank @Size(min = 2, max = 300) String q,
                       @RequestParam(required = false) @Min(1) @Max(20) Integer limit) {
        return new PostMatches(searchService.search(q, limitOrDefault(limit)));
    }

    @GetMapping(path = "/posts/{postId}/similar", version = "1")
    PostMatches similar(@PathVariable UUID postId,
                        @RequestParam(required = false) @Min(1) @Max(20) Integer limit) {
        return new PostMatches(searchService.similarTo(postId, limitOrDefault(limit)));
    }

    @GetMapping(path = "/recommendations", version = "1")
    Recommendations recommendations(@AuthenticationPrincipal Jwt jwt,
                                    @RequestParam(required = false) @Min(1) @Max(20) Integer limit) {
        return searchService.recommendFor(UUID.fromString(jwt.getSubject()), limitOrDefault(limit));
    }

    private static int limitOrDefault(Integer limit) {
        return limit == null ? DEFAULT_LIMIT : limit;
    }

    /** An object, not a bare array: fields (e.g. a cursor) can be added later without breaking clients. */
    record PostMatches(List<PostMatch> posts) {
    }
}
