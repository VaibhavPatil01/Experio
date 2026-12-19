package com.experio.core.comment;

import com.experio.core.common.pagination.CursorPage;
import com.experio.core.common.security.CurrentUser;
import com.experio.core.post.VoteRequest;
import com.experio.core.post.VoteResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Comments are created and listed under their post (/posts/{id}/comments), but once created a
 * comment has its own URL (/comments/{id}): edit, delete, vote and replies need no post id.
 */
@RestController
@RequestMapping("/api/{version}")
class CommentController {

    private final CommentService commentService;

    CommentController(CommentService commentService) {
        this.commentService = commentService;
    }

    @GetMapping(path = "/posts/{postId}/comments", version = "1")
    CursorPage<CommentView> list(@PathVariable UUID postId,
                                 @AuthenticationPrincipal Jwt jwt,
                                 @RequestParam(required = false) @Min(1) @Max(50) Integer limit,
                                 @RequestParam(required = false) @Size(max = 300) String cursor) {
        return commentService.list(postId, CurrentUser.fromNullable(jwt), limit, cursor);
    }

    @PostMapping(path = "/posts/{postId}/comments", version = "1")
    @ResponseStatus(HttpStatus.CREATED)
    CommentView create(@PathVariable UUID postId, @AuthenticationPrincipal Jwt jwt,
                       @Valid @RequestBody CommentRequest request) {
        return commentService.create(postId, CurrentUser.from(jwt), request);
    }

    @GetMapping(path = "/comments/{commentId}/replies", version = "1")
    CursorPage<CommentView> replies(@PathVariable UUID commentId,
                                    @AuthenticationPrincipal Jwt jwt,
                                    @RequestParam(required = false) @Min(1) @Max(50) Integer limit,
                                    @RequestParam(required = false) @Size(max = 300) String cursor) {
        return commentService.replies(commentId, CurrentUser.fromNullable(jwt), limit, cursor);
    }

    @PutMapping(path = "/comments/{commentId}", version = "1")
    CommentView edit(@PathVariable UUID commentId, @AuthenticationPrincipal Jwt jwt,
                     @Valid @RequestBody CommentEditRequest request) {
        return commentService.edit(commentId, CurrentUser.from(jwt), request);
    }

    @DeleteMapping(path = "/comments/{commentId}", version = "1")
    ResponseEntity<Void> delete(@PathVariable UUID commentId, @AuthenticationPrincipal Jwt jwt) {
        commentService.delete(commentId, CurrentUser.from(jwt));
        return ResponseEntity.noContent().build();
    }

    @PutMapping(path = "/comments/{commentId}/vote", version = "1")
    VoteResult vote(@PathVariable UUID commentId, @AuthenticationPrincipal Jwt jwt,
                    @Valid @RequestBody VoteRequest request) {
        return commentService.vote(commentId, CurrentUser.from(jwt), request.value());
    }

    @DeleteMapping(path = "/comments/{commentId}/vote", version = "1")
    VoteResult removeVote(@PathVariable UUID commentId, @AuthenticationPrincipal Jwt jwt) {
        return commentService.removeVote(commentId, CurrentUser.from(jwt));
    }
}
