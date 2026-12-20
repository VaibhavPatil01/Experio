package com.experio.core.comment;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Body of PUT /comments/{id}: only the text can change, never the thread a comment belongs to. */
public record CommentEditRequest(@NotBlank @Size(max = Comment.MAX_LENGTH) String content) {
}
