package com.experio.notification.realtime;

import com.experio.notification.Await;
import com.experio.notification.CommentEvents;
import com.experio.notification.IntegrationTest;
import com.experio.notification.TestJwtConfiguration.TestTokens;
import com.experio.notification.notifications.Notification;
import com.experio.notification.notifications.NotificationRepository;
import com.experio.notification.notifications.NotificationType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.messaging.converter.JacksonJsonMessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import java.lang.reflect.Type;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static com.experio.notification.CommentEvents.payload;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A real STOMP client over a real WebSocket, the way the browser will connect: token in the CONNECT
 * frame, then SUBSCRIBE to the user's own queues.
 */
@IntegrationTest
class NotificationPushIntegrationTest {

    private static final Duration SHORT = Duration.ofSeconds(5);

    @LocalServerPort
    private int port;

    @Autowired
    private TestTokens tokens;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private SimpUserRegistry userRegistry;

    @Autowired
    private NotificationRepository repository;

    @Autowired
    private MockMvc mockMvc;

    private WebSocketStompClient stompClient;
    private final List<StompSession> sessions = new ArrayList<>();

    @BeforeEach
    void setUp() {
        stompClient = new WebSocketStompClient(new StandardWebSocketClient());
        stompClient.setMessageConverter(new JacksonJsonMessageConverter());
        stompClient.setDefaultHeartbeat(new long[] {0, 0});
    }

    @AfterEach
    void tearDown() {
        sessions.stream().filter(StompSession::isConnected).forEach(StompSession::disconnect);
        stompClient.stop();
    }

    @Test
    void aNewNotification_isPushedToItsRecipientOnly_withTheNewUnreadCount() throws Exception {
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        Inbox aliceInbox = connectAndSubscribe(alice);
        Inbox bobInbox = connectAndSubscribe(bob);
        awaitSubscriptions(alice, 2);
        awaitSubscriptions(bob, 2);

        UUID commentId = UUID.randomUUID();
        kafkaTemplate.send(CommentEvents.commentAdded(payload(commentId, bob, alice, null, null, false))).join();

        assertThat(aliceInbox.notifications().poll(Await.TIMEOUT.toSeconds(), TimeUnit.SECONDS))
                .containsEntry("type", "POST_COMMENTED")
                .containsEntry("actorId", bob.toString())
                .containsEntry("commentId", commentId.toString())
                .containsEntry("read", false);
        assertThat(aliceInbox.unreadCounts().poll(SHORT.toSeconds(), TimeUnit.SECONDS)).containsEntry("count", 1);

        // Bob wrote the comment: nothing for him, and Alice's data never reaches his socket
        assertThat(bobInbox.notifications().poll(1, TimeUnit.SECONDS)).isNull();
        assertThat(bobInbox.unreadCounts()).isEmpty();
    }

    @Test
    void readingOnOneTab_updatesTheBadgeOnEveryOpenTab() throws Exception {
        UUID alice = UUID.randomUUID();
        Notification first = insertUnread(alice);
        insertUnread(alice);
        Inbox laptop = connectAndSubscribe(alice);
        Inbox phone = connectAndSubscribe(alice);
        awaitSubscriptions(alice, 4);

        mockMvc.perform(put("/api/v1/notifications/{id}/read", first.id()).with(as(alice)))
                .andExpect(status().isNoContent());
        assertThat(laptop.unreadCounts().poll(SHORT.toSeconds(), TimeUnit.SECONDS)).containsEntry("count", 1);
        assertThat(phone.unreadCounts().poll(SHORT.toSeconds(), TimeUnit.SECONDS)).containsEntry("count", 1);

        mockMvc.perform(put("/api/v1/notifications/read-all").with(as(alice)))
                .andExpect(status().isNoContent());
        assertThat(laptop.unreadCounts().poll(SHORT.toSeconds(), TimeUnit.SECONDS)).containsEntry("count", 0);
        assertThat(phone.unreadCounts().poll(SHORT.toSeconds(), TimeUnit.SECONDS)).containsEntry("count", 0);
    }

    @Test
    void connectingWithoutAValidToken_isRejectedAsUnauthorized() {
        UUID alice = UUID.randomUUID();
        for (String token : new String[] {null, "not-a-jwt", tokens.expired(alice)}) {
            ErrorRecorder errors = new ErrorRecorder();
            CompletableFuture<StompSession> connection = connectAsync(token, errors, new WebSocketHttpHeaders());

            assertThat(connection).as("token %s", token).failsWithin(SHORT);
            assertThat(errors.code()).as("token %s", token).succeedsWithin(SHORT).isEqualTo("UNAUTHORIZED");
        }
    }

    @Test
    void subscribingToAnotherSessionsQueue_isForbidden_andClosesTheConnection() throws Exception {
        ErrorRecorder errors = new ErrorRecorder();
        StompSession session = connect(UUID.randomUUID(), errors);

        // The raw per-session queue that /user/queue/notifications resolves to for SOMEONE ELSE
        session.subscribe("/queue/notifications-user" + UUID.randomUUID(), new Collector(new LinkedBlockingQueue<>()));

        assertThat(errors.code()).succeedsWithin(SHORT).isEqualTo("FORBIDDEN");
        Await.until(() -> !session.isConnected());
    }

    @Test
    void anotherWebsite_cannotOpenTheSocket() {
        WebSocketHttpHeaders handshake = new WebSocketHttpHeaders();
        handshake.setOrigin("https://evil.example");

        assertThat(connectAsync(tokens.valid(UUID.randomUUID()), new ErrorRecorder(), handshake)).failsWithin(SHORT);
    }

    // ---------------------------------------------------------------- helpers

    private record Inbox(BlockingQueue<Map<String, Object>> notifications, BlockingQueue<Map<String, Object>> unreadCounts) {
    }

    private Inbox connectAndSubscribe(UUID user) throws Exception {
        StompSession session = connect(user, new ErrorRecorder());
        Inbox inbox = new Inbox(new LinkedBlockingQueue<>(), new LinkedBlockingQueue<>());
        session.subscribe("/user/queue/notifications", new Collector(inbox.notifications()));
        session.subscribe("/user/queue/unread-count", new Collector(inbox.unreadCounts()));
        return inbox;
    }

    private StompSession connect(UUID user, ErrorRecorder errors) throws Exception {
        StompSession session = connectAsync(tokens.valid(user), errors, new WebSocketHttpHeaders())
                .get(SHORT.toSeconds(), TimeUnit.SECONDS);
        sessions.add(session);
        return session;
    }

    private CompletableFuture<StompSession> connectAsync(String token, ErrorRecorder errors, WebSocketHttpHeaders handshake) {
        StompHeaders connectHeaders = new StompHeaders();
        if (token != null) {
            connectHeaders.add("Authorization", "Bearer " + token);
        }
        return stompClient.connectAsync("ws://localhost:" + port + "/ws/notifications", handshake, connectHeaders, errors);
    }

    /**
     * SUBSCRIBE is asynchronous and the simple broker sends no receipt for it, so wait until the
     * server has registered the subscriptions before triggering a push.
     */
    private void awaitSubscriptions(UUID user, int expected) {
        Await.until(() -> userRegistry.findSubscriptions(subscription ->
                subscription.getSession().getUser().getName().equals(user.toString())).size() == expected);
    }

    private Notification insertUnread(UUID recipient) {
        Notification notification = new Notification(UUID.randomUUID(), recipient, NotificationType.POST_COMMENTED,
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), null, UUID.randomUUID(), null, Instant.now());
        repository.insertIfAbsent(notification);
        return notification;
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor as(UUID user) {
        return jwt().jwt(token -> token.subject(user.toString()));
    }

    /** Collects JSON frames of one subscription. */
    private record Collector(BlockingQueue<Map<String, Object>> queue) implements StompFrameHandler {

        @Override
        public Type getPayloadType(StompHeaders headers) {
            return Map.class;
        }

        @Override
        @SuppressWarnings("unchecked")
        public void handleFrame(StompHeaders headers, Object payload) {
            queue.add((Map<String, Object>) payload);
        }
    }

    /** Captures the code of the STOMP ERROR frame the server sends before closing the connection. */
    private static final class ErrorRecorder extends StompSessionHandlerAdapter {

        private final CompletableFuture<String> code = new CompletableFuture<>();

        CompletableFuture<String> code() {
            return code;
        }

        @Override
        public void handleFrame(StompHeaders headers, Object payload) {
            code.complete(headers.getFirst("message"));
        }
    }
}
