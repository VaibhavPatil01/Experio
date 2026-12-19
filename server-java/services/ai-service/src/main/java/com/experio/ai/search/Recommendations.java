package com.experio.ai.search;

import java.util.List;

/**
 * @param personalized false when the reader has no profile to match against yet: the frontend can then
 *                     ask them to fill in skills and roles instead of showing an empty box
 */
public record Recommendations(boolean personalized, List<PostMatch> posts) {

    static Recommendations needsProfile() {
        return new Recommendations(false, List.of());
    }
}
