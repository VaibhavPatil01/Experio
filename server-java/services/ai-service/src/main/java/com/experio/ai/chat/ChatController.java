package com.experio.ai.chat;

import com.experio.ai.quota.AiFeature;
import com.experio.ai.quota.AiQuota;
import com.experio.ai.quota.QuotaReservation;
import com.experio.ai.quota.QuotaStatus;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The AI assistant ("RAG chat"). Everything here except {@code /guest} needs a token: conversations are personal, and every
 * answer costs a Gemini call. The user always comes from the verified token's {@code sub}.
 */
@RestController
@RequestMapping("/api/{version}/ai/chat")
class ChatController {

    private final ChatSessionService sessions;
    private final ChatResponder responder;
    private final ChatStreamExecutor executor;
    private final AiQuota quota;
    private final ChatProperties properties;

    ChatController(ChatSessionService sessions, ChatResponder responder, ChatStreamExecutor executor,
                   AiQuota quota, ChatProperties properties) {
        this.sessions = sessions;
        this.responder = responder;
        this.executor = executor;
        this.quota = quota;
        this.properties = properties;
    }

    // ---------------------------------------------------------------- conversations

    @PostMapping(path = "/sessions", version = "1")
    ResponseEntity<ChatSessionResponse> create(@AuthenticationPrincipal Jwt jwt,
                                               @Valid @RequestBody(required = false) CreateSession body) {
        ChatSession session = sessions.create(userId(jwt), body == null ? null : body.title());
        return ResponseEntity
                .created(ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(session.id()).toUri())
                .body(ChatSessionResponse.from(session));
    }

    @GetMapping(path = "/sessions", version = "1")
    ChatPages.SessionPage list(@AuthenticationPrincipal Jwt jwt,
                               @RequestParam(required = false) @Size(max = 100) String q,
                               @RequestParam(required = false) @Min(1) @Max(50) Integer limit,
                               @RequestParam(required = false) @Size(max = 200) String cursor) {
        return sessions.list(userId(jwt), q, limit, cursor);
    }

    @GetMapping(path = "/sessions/{sessionId}", version = "1")
    ChatSessionResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID sessionId) {
        return ChatSessionResponse.from(sessions.get(userId(jwt), sessionId));
    }

    /** Rename and/or pin: PATCH, because only the fields that are sent change. */
    @PatchMapping(path = "/sessions/{sessionId}", version = "1")
    ChatSessionResponse update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID sessionId,
                               @Valid @RequestBody UpdateSession body) {
        return ChatSessionResponse.from(sessions.update(userId(jwt), sessionId, body.title(), body.pinned()));
    }

    @DeleteMapping(path = "/sessions/{sessionId}", version = "1")
    ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID sessionId) {
        sessions.delete(userId(jwt), sessionId);
        return ResponseEntity.noContent().build();
    }

    // ---------------------------------------------------------------- messages

    @GetMapping(path = "/sessions/{sessionId}/messages", version = "1")
    ChatPages.MessagePage messages(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID sessionId,
                                   @RequestParam(required = false) @Min(1) @Max(100) Integer limit,
                                   @RequestParam(required = false) @Size(max = 200) String cursor) {
        return sessions.messages(userId(jwt), sessionId, limit, cursor);
    }

    /**
     * Ask a question; the answer streams back as Server-Sent Events. POST (not GET + EventSource),
     * because it creates a message and carries a body; the frontend reads the stream with fetch().
     * <p>
     * Validation, ownership and quota are checked first, so they still produce normal 400 / 404 / 429
     * responses. Then the request thread is released at once: the answer is produced on a virtual
     * thread and written to the open connection as it arrives.
     */
    @PostMapping(path = "/sessions/{sessionId}/messages", version = "1")
    SseEmitter ask(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID sessionId,
                   @Valid @RequestBody AskQuestion body) {
        ChatTurn turn = sessions.begin(userId(jwt), sessionId, body.content().strip());
        SseEmitter emitter = new SseEmitter(properties.streamTimeout().toMillis());
        executor.submit(() -> responder.answer(turn, new SseChatEventSink(emitter)));
        return emitter;
    }

    /** Answer the latest question again (the latest answer is replaced). Streams like {@link #ask}. */
    @PostMapping(path = "/sessions/{sessionId}/messages/{messageId}/regenerate", version = "1")
    SseEmitter regenerate(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID sessionId, @PathVariable UUID messageId) {
        ChatTurn turn = sessions.beginRegenerate(userId(jwt), sessionId, messageId);
        SseEmitter emitter = new SseEmitter(properties.streamTimeout().toMillis());
        executor.submit(() -> responder.answer(turn, new SseChatEventSink(emitter)));
        return emitter;
    }

    /** Out of the bin (within 30 days of deleting it). */
    @PutMapping(path = "/sessions/{sessionId}/restore", version = "1")
    ChatSessionResponse restore(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID sessionId) {
        return ChatSessionResponse.from(sessions.restore(userId(jwt), sessionId));
    }

    /** Keeps a conversation the user had as a guest (it lived in the browser) after signing in. */
    @PostMapping(path = "/sessions/import", version = "1")
    ResponseEntity<ChatSessionResponse> importConversation(@AuthenticationPrincipal Jwt jwt,
                                                           @Valid @RequestBody ImportConversation body) {
        ChatSession session = sessions.importConversation(userId(jwt), body.title(), body.messages().stream()
                .map(message -> new ChatSessionService.ImportedMessage(message.role(), message.content()))
                .toList());
        return ResponseEntity
                .created(ServletUriComponentsBuilder.fromCurrentContextPath()
                        .path("/api/v1/ai/chat/sessions/{id}").buildAndExpand(session.id()).toUri())
                .body(ChatSessionResponse.from(session));
    }

    /**
     * Try the assistant without an account. Nothing is stored: the browser keeps the conversation and
     * sends the latest messages with each question. The daily quota counts per client address.
     */
    @PostMapping(path = "/guest", version = "1")
    SseEmitter askAsGuest(@Valid @RequestBody GuestQuestion body, HttpServletRequest request) {
        QuotaReservation reservation = quota.reserve(guestKey(request.getRemoteAddr()), AiFeature.GUEST_CHAT);
        List<GuestMessage> recent = body.history() == null ? List.of() : body.history();
        List<ChatMessage> history = recent.subList(Math.max(0, recent.size() - properties.historyMessages()), recent.size())
                .stream()
                .map(message -> message.role() == ChatMessage.Role.USER
                        ? ChatMessage.question(null, message.content().strip(), Instant.EPOCH)
                        : ChatMessage.answer(null, message.content().strip(), ChatMessage.Status.COMPLETED,
                                List.of(), null, null, null, Instant.EPOCH))
                .toList();
        SseEmitter emitter = new SseEmitter(properties.streamTimeout().toMillis());
        executor.submit(() -> responder.answerGuest(body.content().strip(), history, reservation, new SseChatEventSink(emitter)));
        return emitter;
    }

    /**
     * The quota key of a guest: a UUID derived from the address (the quota store is keyed by user id).
     * IPv6 counts per /64, the block one household or phone usually gets: otherwise a client could use
     * a fresh address for every question.
     */
    static UUID guestKey(String address) {
        String network = address.contains(":")
                ? String.join(":", Arrays.copyOf(address.split(":"), 4))
                : address;
        return UUID.nameUUIDFromBytes(("guest:" + network).getBytes(StandardCharsets.UTF_8));
    }

    /** Thumbs up / down on an answer ({@code null} removes the rating). Idempotent, hence PUT. */
    @PutMapping(path = "/sessions/{sessionId}/messages/{messageId}/feedback", version = "1")
    ResponseEntity<Void> rate(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID sessionId,
                              @PathVariable UUID messageId, @Valid @RequestBody RateAnswer body) {
        sessions.rate(userId(jwt), sessionId, messageId,
                body.value() == null ? null : ChatMessage.Feedback.valueOf(body.value()));
        return ResponseEntity.noContent().build();
    }

    /** "12 of 20 answers left today" for the UI, before the user hits the limit. */
    @GetMapping(path = "/quota", version = "1")
    QuotaStatus quota(@AuthenticationPrincipal Jwt jwt) {
        return quota.status(userId(jwt), AiFeature.CHAT);
    }

    private static UUID userId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }

    // ---------------------------------------------------------------- request bodies

    record CreateSession(@Size(max = 120) String title) {
    }

    /** At least one field; a title, if sent, must not be blank. */
    record UpdateSession(@Size(min = 1, max = 120) @Pattern(regexp = ".*\\S.*", message = "must not be blank") String title,
                         Boolean pinned) {

        @AssertTrue(message = "send a title, pinned, or both")
        boolean isAnyFieldSet() {
            return title != null || pinned != null;
        }
    }

    /** Plain text up to 4,000 characters: enough for a detailed question, and a cap on prompt cost. */
    record AskQuestion(@NotBlank @Size(max = 4000) String content) {
    }

    record RateAnswer(@Pattern(regexp = "LIKE|DISLIKE") String value) {
    }

    record ImportedMessage(@NotNull ChatMessage.Role role, @NotBlank @Size(max = 8000) String content) {
    }

    record ImportConversation(@Size(max = 120) String title,
                              @NotEmpty @Size(max = 60) List<@NotNull @Valid ImportedMessage> messages) {
    }

    record GuestMessage(@NotNull ChatMessage.Role role, @NotBlank @Size(max = 8000) String content) {
    }

    record GuestQuestion(@NotBlank @Size(max = 4000) String content,
                         @Size(max = 20) List<@NotNull @Valid GuestMessage> history) {
    }
}
