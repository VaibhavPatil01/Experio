package com.experio.ai.users;

import com.experio.ai.vector.VectorIndex;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * One point per user whose profile describes their interests: the "taste vector" recommendations
 * search with.
 * <p>
 * Embedded once per profile change, not per request: the Node app re-embedded the profile on every
 * recommendations call, which cost a Gemini call (and its latency) each time a page was opened.
 */
@Component
public class UserIndex {

    private final VectorIndex vectors;

    UserIndex(@Qualifier("userVectors") VectorIndex vectors) {
        this.vectors = vectors;
    }

    VectorIndex.Outcome update(UUID userId, long version, ProfileSnapshot profile) {
        Optional<String> document = UserDocumentBuilder.build(profile);
        if (document.isEmpty()) {
            // The user emptied their profile: forget the old vector instead of recommending from it
            vectors.delete(userId);
            return VectorIndex.Outcome.INDEXED;
        }
        return vectors.upsert(userId, version, document.get(), Map.of("userId", userId.toString()));
    }

    /** Empty when the user has no (meaningful) profile yet. */
    public Optional<List<Float>> vectorOf(UUID userId) {
        return vectors.vectorOf(userId);
    }

    /**
     * The profile as text (skills, roles, experience...), as it was embedded. The chat uses it to
     * personalize answers, without asking core-service: the copy here is kept up to date by events.
     */
    public Optional<String> profileText(UUID userId) {
        return vectors.textOf(userId);
    }
}
