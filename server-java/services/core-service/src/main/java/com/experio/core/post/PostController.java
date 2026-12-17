package com.experio.core.post;

import com.experio.core.common.error.PreconditionRequiredException;
import com.experio.core.common.error.StaleVersionException;
import com.experio.core.common.pagination.CursorPage;
import com.experio.core.common.security.CurrentUser;
import com.experio.core.post.feed.PostFeedQuery;
import com.experio.core.post.feed.PostFeedService;
import com.experio.core.post.feed.PostSummary;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.UUID;

/**
 * Post CRUD. Optimistic concurrency uses standard HTTP conditional requests:
 * GET returns {@code ETag: "<version>"}, PUT must send it back in {@code If-Match}.
 */
@RestController
@RequestMapping("/api/{version}/posts")
class PostController {

    private final PostService postService;
    private final PostFeedService postFeedService;

    PostController(PostService postService, PostFeedService postFeedService) {
        this.postService = postService;
        this.postFeedService = postFeedService;
    }

    /** Public feed with filters, full-text search and keyset pagination. */
    @GetMapping(version = "1")
    CursorPage<PostSummary> list(@Valid @ModelAttribute PostFeedQuery query, @AuthenticationPrincipal Jwt jwt) {
        return postFeedService.list(query, CurrentUser.fromNullable(jwt));
    }

    @PostMapping(version = "1")
    ResponseEntity<PostResponse> create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody PostRequest request) {
        PostResponse created = postService.create(CurrentUser.from(jwt), request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(created.id()).toUri();
        return ResponseEntity.created(location).eTag(etag(created)).body(created);
    }

    @GetMapping(path = "/{id}", version = "1")
    ResponseEntity<PostResponse> get(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        PostResponse post = postService.view(id, CurrentUser.fromNullable(jwt));
        return ResponseEntity.ok().eTag(etag(post)).body(post);
    }

    @PutMapping(path = "/{id}", version = "1")
    ResponseEntity<PostResponse> update(@PathVariable UUID id,
                                        @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch,
                                        @AuthenticationPrincipal Jwt jwt,
                                        @Valid @RequestBody PostRequest request) {
        PostResponse updated = postService.update(id, CurrentUser.from(jwt), parseIfMatch(ifMatch), request);
        return ResponseEntity.ok().eTag(etag(updated)).body(updated);
    }

    @DeleteMapping(path = "/{id}", version = "1")
    ResponseEntity<Void> delete(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        postService.delete(id, CurrentUser.from(jwt));
        return ResponseEntity.noContent().build();
    }

    private static String etag(PostResponse post) {
        return "\"" + post.version() + "\"";
    }

    /** Accepts {@code "3"} or the weak form {@code W/"3"}. */
    private static long parseIfMatch(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new PreconditionRequiredException();
        }
        String value = ifMatch.trim();
        if (value.startsWith("W/")) {
            value = value.substring(2);
        }
        value = value.replace("\"", "");
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw new StaleVersionException("Unparseable If-Match header: " + ifMatch);
        }
    }
}
