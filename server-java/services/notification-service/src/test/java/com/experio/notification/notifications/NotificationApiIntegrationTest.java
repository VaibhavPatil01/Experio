package com.experio.notification.notifications;

import com.experio.notification.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class NotificationApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private NotificationRepository repository;

    private final UUID me = UUID.randomUUID();
    private final UUID someoneElse = UUID.randomUUID();
    private final Instant base = Instant.parse("2026-12-01T00:00:00Z");

    private List<Notification> mine;

    @BeforeEach
    void setUp() {
        // 5 for me (index 0 = oldest), 1 for someone else
        mine = List.of(add(me, 0), add(me, 1), add(me, 2), add(me, 3), add(me, 4));
        add(someoneElse, 5);
    }

    @Test
    void list_returnsOnlyMyNotifications_newestFirst_pageByPage() throws Exception {
        String first = mockMvc.perform(get("/api/v1/notifications").param("limit", "2").with(as(me)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].id").value(mine.get(4).id().toString()))
                .andExpect(jsonPath("$.items[1].id").value(mine.get(3).id().toString()))
                .andExpect(jsonPath("$.items[0].read").value(false))
                .andReturn().getResponse().getContentAsString();

        String second = mockMvc.perform(get("/api/v1/notifications").param("limit", "2")
                        .param("cursor", JsonPath.<String>read(first, "$.nextCursor")).with(as(me)))
                .andExpect(jsonPath("$.items[0].id").value(mine.get(2).id().toString()))
                .andExpect(jsonPath("$.items[1].id").value(mine.get(1).id().toString()))
                .andReturn().getResponse().getContentAsString();

        mockMvc.perform(get("/api/v1/notifications").param("limit", "2")
                        .param("cursor", JsonPath.<String>read(second, "$.nextCursor")).with(as(me)))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(mine.get(0).id().toString()))
                .andExpect(jsonPath("$.nextCursor").doesNotExist());
    }

    @Test
    void markRead_isIdempotent_andUpdatesTheUnreadCount() throws Exception {
        mockMvc.perform(get("/api/v1/notifications/unread-count").with(as(me)))
                .andExpect(jsonPath("$.count").value(5));

        String id = mine.get(2).id().toString();
        mockMvc.perform(put("/api/v1/notifications/" + id + "/read").with(as(me))).andExpect(status().isNoContent());
        mockMvc.perform(put("/api/v1/notifications/" + id + "/read").with(as(me))).andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/notifications/unread-count").with(as(me)))
                .andExpect(jsonPath("$.count").value(4));
        mockMvc.perform(get("/api/v1/notifications").param("unreadOnly", "true").with(as(me)))
                .andExpect(jsonPath("$.items.length()").value(4))
                .andExpect(jsonPath("$.items[?(@.id == '" + id + "')]").isEmpty());

        mockMvc.perform(put("/api/v1/notifications/read-all").with(as(me))).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/notifications/unread-count").with(as(me)))
                .andExpect(jsonPath("$.count").value(0));
        // Someone else's inbox is untouched
        mockMvc.perform(get("/api/v1/notifications/unread-count").with(as(someoneElse)))
                .andExpect(jsonPath("$.count").value(1));
    }

    @Test
    void someoneElsesNotification_looksExactlyLikeAMissingOne() throws Exception {
        Notification theirs = repository.page(someoneElse, false, null, 1).getFirst();

        mockMvc.perform(put("/api/v1/notifications/" + theirs.id() + "/read").with(as(me)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOTIFICATION_NOT_FOUND"));
        mockMvc.perform(put("/api/v1/notifications/" + UUID.randomUUID() + "/read").with(as(me)))
                .andExpect(status().isNotFound());

        assertThat(repository.unreadCount(someoneElse)).isEqualTo(1);
    }

    @Test
    void badRequests_andMissingTokens_areRejected() throws Exception {
        mockMvc.perform(get("/api/v1/notifications")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/notifications").param("limit", "0").with(as(me))).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/notifications").param("cursor", "garbage!").with(as(me)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CURSOR"));
    }

    private Notification add(UUID recipient, int minutesAfterBase) {
        Notification notification = new Notification(UUID.randomUUID(), recipient, NotificationType.POST_COMMENTED,
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), null,
                base.plusSeconds(60L * minutesAfterBase));
        repository.insertIfAbsent(notification);
        return notification;
    }

    private static RequestPostProcessor as(UUID user) {
        return jwt().jwt(token -> token.subject(user.toString()));
    }
}
