package com.experio.notification.events;

import com.experio.notification.notifications.Notification;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.experio.notification.notifications.NotificationType.COMMENT_REPLIED;
import static com.experio.notification.notifications.NotificationType.POST_COMMENTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

class CommentNotificationPlannerTest {

    private static final UUID EVENT = UUID.randomUUID();
    private static final Instant AT = Instant.parse("2026-12-19T10:00:00Z");

    private final UUID postAuthor = UUID.randomUUID();
    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();
    private final UUID carol = UUID.randomUUID();

    @Test
    void topLevelComment_notifiesThePostAuthor() {
        List<Notification> planned = plan(event(alice, postAuthor, null, null, false));

        assertThat(planned).extracting(Notification::recipientId, Notification::type, Notification::actorId)
                .containsExactly(tuple(postAuthor, POST_COMMENTED, alice));
        assertThat(planned.getFirst().sourceEventId()).isEqualTo(EVENT);
        assertThat(planned.getFirst().createdAt()).isEqualTo(AT);
    }

    @Test
    void reply_notifiesTheThreadAuthor_notThePostAuthor() {
        assertThat(plan(event(bob, postAuthor, alice, null, false)))
                .extracting(Notification::recipientId, Notification::type)
                .containsExactly(tuple(alice, COMMENT_REPLIED));
    }

    @Test
    void replyToAReply_notifiesTheAnsweredUser_andTheThreadAuthor_once_each() {
        assertThat(plan(event(carol, postAuthor, alice, bob, false)))
                .extracting(Notification::recipientId)
                .containsExactly(bob, alice);

        // Answering the thread author's own reply: one notification, not two
        assertThat(plan(event(carol, postAuthor, alice, alice, false)))
                .extracting(Notification::recipientId)
                .containsExactly(alice);
    }

    @Test
    void nobodyIsNotifiedAboutTheirOwnComment() {
        assertThat(plan(event(postAuthor, postAuthor, null, null, false))).isEmpty();
        assertThat(plan(event(alice, postAuthor, alice, null, false))).isEmpty();
    }

    @Test
    void missingRecipients_areSkipped() {
        // Post author's account was deleted
        assertThat(plan(event(alice, null, null, null, false))).isEmpty();
    }

    @Test
    void anAnonymousAuthor_isNeverRevealed() {
        // The anonymous post's author replies to Alice: Alice is notified, but without an actor
        assertThat(plan(event(postAuthor, postAuthor, alice, null, true)))
                .extracting(Notification::recipientId, Notification::actorId)
                .containsExactly(tuple(alice, null));
    }

    private static List<Notification> plan(CommentAddedPayload event) {
        return CommentNotificationPlanner.plan(EVENT, AT, event);
    }

    private static CommentAddedPayload event(UUID commenter, UUID postAuthor, UUID parentAuthor, UUID replyTo, boolean anonymous) {
        return new CommentAddedPayload(UUID.randomUUID(), UUID.randomUUID(), commenter, postAuthor, parentAuthor, replyTo, anonymous);
    }
}
