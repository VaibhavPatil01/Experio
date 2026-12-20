package com.experio.core.post;

import com.experio.core.common.security.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Votes and bookmarks are modelled as sub-resources that the caller sets (PUT) or removes (DELETE),
 * not as "toggle" actions (POST): PUT and DELETE are idempotent by HTTP definition, so clients and
 * proxies may safely retry them.
 */
@RestController
@RequestMapping("/api/{version}/posts/{postId}")
class PostEngagementController {

    private final PostEngagementService engagementService;

    PostEngagementController(PostEngagementService engagementService) {
        this.engagementService = engagementService;
    }

    @PutMapping(path = "/vote", version = "1")
    VoteResult vote(@PathVariable UUID postId, @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody VoteRequest request) {
        return engagementService.vote(postId, CurrentUser.from(jwt), request.value());
    }

    @DeleteMapping(path = "/vote", version = "1")
    VoteResult removeVote(@PathVariable UUID postId, @AuthenticationPrincipal Jwt jwt) {
        return engagementService.removeVote(postId, CurrentUser.from(jwt));
    }

    @PutMapping(path = "/bookmark", version = "1")
    ResponseEntity<Void> bookmark(@PathVariable UUID postId, @AuthenticationPrincipal Jwt jwt) {
        engagementService.bookmark(postId, CurrentUser.from(jwt));
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping(path = "/bookmark", version = "1")
    ResponseEntity<Void> removeBookmark(@PathVariable UUID postId, @AuthenticationPrincipal Jwt jwt) {
        engagementService.removeBookmark(postId, CurrentUser.from(jwt));
        return ResponseEntity.noContent().build();
    }
}
