package com.experio.core.post;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;

/** Body of PUT /posts/{id}/vote: 1 = upvote, -1 = downvote. Removing a vote is DELETE. */
public record VoteRequest(@NotNull Integer value) {

    @JsonIgnore
    @AssertTrue(message = "must be 1 (upvote) or -1 (downvote)")
    public boolean isValueValid() {
        return value == null || value == 1 || value == -1;
    }
}
