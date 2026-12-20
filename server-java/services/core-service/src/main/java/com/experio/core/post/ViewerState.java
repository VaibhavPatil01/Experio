package com.experio.core.post;

/**
 * What the current viewer has done to a post.
 *
 * @param myVote     1, -1, or null when the viewer has not voted (or is not logged in)
 * @param bookmarked whether the viewer saved the post
 */
public record ViewerState(Integer myVote, boolean bookmarked) {

    public static final ViewerState NONE = new ViewerState(null, false);
}
