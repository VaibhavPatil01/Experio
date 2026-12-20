package com.experio.notification.events;

import com.experio.notification.notifications.Notification;
import com.experio.notification.notifications.NotificationType;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class MatchNotificationPlannerTest {

    private final UUID eventId = UUID.randomUUID();
    private final UUID postId = UUID.randomUUID();
    private final Instant occurredAt = Instant.parse("2026-12-20T10:00:00Z");
    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();

    @Test
    void everyMatchedUser_getsOneMatchNotification_withoutAnActor() {
        List<Notification> planned = plan(new PostMatchedPayload.Match(alice, 82), new PostMatchedPayload.Match(bob, 51));

        assertThat(planned).extracting(Notification::recipientId).containsExactly(alice, bob);
        assertThat(planned).allSatisfy(n -> {
            assertThat(n.type()).isEqualTo(NotificationType.POST_MATCHED);
            assertThat(n.actorId()).isNull();
            assertThat(n.commentId()).isNull();
            assertThat(n.postId()).isEqualTo(postId);
            assertThat(n.sourceEventId()).isEqualTo(eventId);
            assertThat(n.createdAt()).isEqualTo(occurredAt);
        });
        assertThat(planned).extracting(Notification::matchPercent).containsExactly(82, 51);
    }

    @Test
    void repeatedOrMissingUsers_areHandled_andPercentagesKeptInRange() {
        List<Notification> planned = plan(
                new PostMatchedPayload.Match(alice, 140),
                new PostMatchedPayload.Match(alice, 20),
                new PostMatchedPayload.Match(null, 50),
                null,
                new PostMatchedPayload.Match(bob, -3));

        assertThat(planned).extracting(Notification::recipientId).containsExactly(alice, bob);
        assertThat(planned).extracting(Notification::matchPercent).containsExactly(100, 0);
    }

    private List<Notification> plan(PostMatchedPayload.Match... matches) {
        return MatchNotificationPlanner.plan(eventId, occurredAt, new PostMatchedPayload(postId, Arrays.asList(matches)));
    }
}
