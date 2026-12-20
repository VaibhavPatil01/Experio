package com.experio.core.comment;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * Body of POST /posts/{id}/comments and PUT /comments/{id}.
 * <p>
 * Comments are plain text, not HTML: nothing is sanitized because nothing is rendered as markup.
 * The frontend must display them as text (never innerHTML), which is what makes plain text safe.
 *
 * @param parentId the comment being answered (any comment of the post; replies to a reply are
 *                 attached to the same thread). Ignored on edit.
 */
public record CommentRequest(
        @NotBlank @Size(max = Comment.MAX_LENGTH) String content,
        UUID parentId
) {
}
