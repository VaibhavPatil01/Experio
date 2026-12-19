package com.experio.core.post;

/** Counts after a vote change, so the client can update the UI without re-fetching the post. */
public record VoteResult(int upvoteCount, int downvoteCount, int score, Integer myVote) {
}
