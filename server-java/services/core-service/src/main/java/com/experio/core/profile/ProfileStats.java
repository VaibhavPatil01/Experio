package com.experio.core.profile;

/**
 * Activity numbers on a public profile. Only activity that is publicly attributed to the user counts:
 * anonymous posts (and the owner's comments on them) are left out, otherwise the numbers would leak
 * which anonymous posts are theirs ("post count went from 3 to 4 when that anonymous post appeared").
 */
public record ProfileStats(long postCount, long upvotesReceived, long postViews, long commentCount) {
}
