package com.experio.ai.matching;

import com.experio.ai.posts.PostSnapshot;
import com.experio.ai.search.SearchProperties;
import com.experio.ai.vector.VectorIndex;
import io.qdrant.client.ConditionFactory;
import io.qdrant.client.PointIdFactory;
import io.qdrant.client.grpc.Common.Filter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * "A new interview experience matches your profile": when a post is published, find the users whose
 * profile vector is close to the post's vector and announce them in one {@code post.matched.v1} event.
 * notification-service turns that into notifications (and real-time pushes).
 * <p>
 * The reverse of recommendations: there one user looks for close posts, here one post looks for close
 * users, in the users collection. Both vectors already exist (each embedded once, when it changed),
 * so this costs one Qdrant query and no Gemini call.
 */
@Component
public class PostMatchNotifier {

    private static final Logger log = LoggerFactory.getLogger(PostMatchNotifier.class);

    private final VectorIndex posts;
    private final VectorIndex users;
    private final MatchEventPublisher publisher;
    private final MatchingProperties properties;
    private final SearchProperties scale;
    private final Clock clock;

    PostMatchNotifier(@Qualifier("postVectors") VectorIndex posts, @Qualifier("userVectors") VectorIndex users,
                      MatchEventPublisher publisher, MatchingProperties properties, SearchProperties scale,
                      Clock clock) {
        this.posts = posts;
        this.users = users;
        this.publisher = publisher;
        this.properties = properties;
        this.scale = scale;
        this.clock = clock;
    }

    /** Called after the post was indexed. Failures propagate, so the post event is retried. */
    public void postPublished(PostSnapshot post) {
        if (!properties.enabled()) {
            return;
        }
        if (post.createdAt().isBefore(clock.instant().minus(properties.maxPostAge()))) {
            // A replay of history (new consumer group): the post is not new for anyone any more
            log.debug("Post {} from {} is too old to announce", post.postId(), post.createdAt());
            return;
        }
        List<PostMatchedEvent.Match> matches = matchesFor(post.postId(), post.authorId());
        if (matches.isEmpty()) {
            return;
        }
        publisher.publish(new PostMatchedEvent(post.postId(), matches));
        log.info("Post {} matches {} user profile(s)", post.postId(), matches.size());
    }

    /** Best matches first; never the author (their own profile is naturally close to their post). */
    List<PostMatchedEvent.Match> matchesFor(UUID postId, UUID authorId) {
        Optional<List<Float>> vector = posts.vectorOf(postId);
        if (vector.isEmpty()) {
            // Deleted in the meantime (or this is a stale replay): nothing to announce
            return List.of();
        }
        Filter.Builder filter = Filter.newBuilder();
        if (authorId != null) {
            // A user's point id IS their user id, so no payload index is needed for this condition
            filter.addMustNot(ConditionFactory.hasId(PointIdFactory.id(authorId)));
        }
        return users.nearest(vector.get(), filter.build(), properties.maxRecipients(), properties.minSimilarity())
                .stream()
                .map(point -> new PostMatchedEvent.Match(UUID.fromString(point.getId().getUuid()),
                        scale.matchPercent(point.getScore())))
                .toList();
    }
}
