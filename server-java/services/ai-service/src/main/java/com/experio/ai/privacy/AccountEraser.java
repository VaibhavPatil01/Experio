package com.experio.ai.privacy;

import com.experio.ai.posts.PostPayload;
import com.experio.ai.vector.VectorIndex;
import io.qdrant.client.ConditionFactory;
import io.qdrant.client.grpc.Common.Filter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.UUID;

/**
 * Erases everything ai-service keeps about a user who deleted their account. The one place that
 * lists it, so a reviewer (or a data-protection request) can check it at a glance:
 * <ul>
 *   <li>chat conversations, with their messages and summaries (PostgreSQL);</li>
 *   <li>resume analyses: resume text, targets, reports (PostgreSQL);</li>
 *   <li>the profile vector and the profile text it was built from (Qdrant, users collection);</li>
 *   <li>the author id on their posts (Qdrant, posts collection). The posts themselves stay searchable,
 *       as they stay readable in core-service, but no longer point to the person.</li>
 * </ul>
 * Daily AI quota counters in Redis hold only counts and expire by themselves within two days.
 * <p>
 * <b>Order.</b> The tombstone is committed first: from then on no new chat or analysis can start for
 * the user, so nothing is created behind the erase. Every step is idempotent, so when one fails
 * (Qdrant down) the Kafka listener simply runs the whole erase again.
 */
@Component
public class AccountEraser {

    private static final Logger log = LoggerFactory.getLogger(AccountEraser.class);

    private final DeletedUsers deletedUsers;
    private final JdbcClient jdbc;
    private final VectorIndex userVectors;
    private final VectorIndex postVectors;
    private final Clock clock;

    AccountEraser(DeletedUsers deletedUsers, JdbcClient jdbc,
                  @Qualifier("userVectors") VectorIndex userVectors,
                  @Qualifier("postVectors") VectorIndex postVectors,
                  Clock clock) {
        this.deletedUsers = deletedUsers;
        this.jdbc = jdbc;
        this.userVectors = userVectors;
        this.postVectors = postVectors;
        this.clock = clock;
    }

    public void erase(UUID userId) {
        deletedUsers.remember(userId, clock.instant());

        // Messages go with their session (ON DELETE CASCADE). A resume job still running for the user
        // finds its row gone; its fenced update then changes nothing.
        int chats = jdbc.sql("DELETE FROM chat_sessions WHERE user_id = :userId").param("userId", userId).update();
        int analyses = jdbc.sql("DELETE FROM resume_analyses WHERE user_id = :userId").param("userId", userId).update();

        userVectors.delete(userId);
        postVectors.deletePayloadField(PostPayload.AUTHOR_ID, Filter.newBuilder()
                .addMust(ConditionFactory.matchKeyword(PostPayload.AUTHOR_ID, userId.toString()))
                .build());

        log.info("Erased account {}: {} chat sessions, {} resume analyses, profile vector, post authorship",
                userId, chats, analyses);
    }
}
