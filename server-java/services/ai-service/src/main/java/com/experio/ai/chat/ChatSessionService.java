package com.experio.ai.chat;

import com.experio.ai.privacy.DeletedUsers;
import com.experio.ai.quota.AiFeature;
import com.experio.ai.quota.AiQuota;
import com.experio.ai.quota.QuotaReservation;
import com.experio.ai.web.Cursors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Conversations and their messages: everything about chat except producing an answer (that is
 * {@link ChatResponder}). The user id always comes from the verified token.
 */
@Service
class ChatSessionService {

    static final int DEFAULT_PAGE_SIZE = 20;
    static final int DEFAULT_MESSAGE_PAGE_SIZE = 50;

    private final ChatSessionRepository sessions;
    private final ChatMessageRepository messages;
    private final AiQuota quota;
    private final DeletedUsers deletedUsers;
    private final TransactionTemplate transaction;
    private final Clock clock;

    ChatSessionService(ChatSessionRepository sessions, ChatMessageRepository messages, AiQuota quota,
                       DeletedUsers deletedUsers, TransactionTemplate transaction, Clock clock) {
        this.sessions = sessions;
        this.messages = messages;
        this.quota = quota;
        this.deletedUsers = deletedUsers;
        this.transaction = transaction;
        this.clock = clock;
    }

    ChatSession create(UUID userId, String title) {
        deletedUsers.requireActive(userId); // an erased account must not start collecting data again
        Instant now = clock.instant();
        ChatSession session = new ChatSession(UUID.randomUUID(), userId, blankToNull(title), false, null, 0, now, now);
        sessions.insert(session);
        return session;
    }

    ChatPages.SessionPage list(UUID userId, String query, Integer limit, String cursor) {
        int size = limit == null ? DEFAULT_PAGE_SIZE : limit;
        // One extra row tells whether there is a next page, without a count query
        List<ChatSession> rows = sessions.page(userId, blankToNull(query), ChatSessionCursor.decodeOrNull(cursor), size + 1);
        boolean more = rows.size() > size;
        List<ChatSession> page = more ? rows.subList(0, size) : rows;
        return new ChatPages.SessionPage(
                page.stream().map(ChatSessionResponse::from).toList(),
                more ? ChatSessionCursor.after(page.getLast()).encode() : null);
    }

    ChatSession get(UUID userId, UUID sessionId) {
        return sessions.findOwned(sessionId, userId).orElseThrow(ChatNotFoundException::session);
    }

    ChatSession update(UUID userId, UUID sessionId, String title, Boolean pinned) {
        return sessions.update(sessionId, userId, title == null ? null : title.strip(), pinned)
                .orElseThrow(ChatNotFoundException::session);
    }

    void delete(UUID userId, UUID sessionId) {
        if (!sessions.delete(sessionId, userId)) {
            throw ChatNotFoundException.session();
        }
    }

    ChatPages.MessagePage messages(UUID userId, UUID sessionId, Integer limit, String cursor) {
        get(userId, sessionId); // ownership
        int size = limit == null ? DEFAULT_MESSAGE_PAGE_SIZE : limit;
        Long beforeSeq = Cursors.decode(cursor, 1, parts -> Long.parseLong(parts[0]));
        List<ChatMessage> rows = messages.pageBefore(sessionId, beforeSeq, size + 1);
        boolean more = rows.size() > size;
        // Oldest first: the extra (oldest) row is the first one
        List<ChatMessage> page = more ? rows.subList(1, rows.size()) : rows;
        return new ChatPages.MessagePage(
                page.stream().map(ChatMessageResponse::from).toList(),
                more ? Cursors.encode(String.valueOf(page.getFirst().seq())) : null);
    }

    void rate(UUID userId, UUID sessionId, UUID messageId, ChatMessage.Feedback feedback) {
        get(userId, sessionId); // ownership
        if (!messages.setFeedback(sessionId, messageId, feedback)) {
            throw ChatNotFoundException.answer();
        }
    }

    /**
     * Everything that can still fail with a normal HTTP status, done before the SSE stream starts:
     * ownership (404), quota (429 / 503), saving the question. Once the stream has started, the status
     * is already 200 and errors can only be reported as events.
     */
    ChatTurn begin(UUID userId, UUID sessionId, String content) {
        ChatSession session = get(userId, sessionId);
        QuotaReservation reservation = quota.reserve(userId, AiFeature.CHAT);
        try {
            ChatMessage question = transaction.execute(status -> {
                ChatMessage saved = messages.insert(ChatMessage.question(sessionId, content, clock.instant()));
                sessions.touch(sessionId, saved.createdAt(), ChatTitles.fromFirstMessage(content));
                return saved;
            });
            return new ChatTurn(session, question, reservation);
        } catch (RuntimeException e) {
            quota.release(reservation);
            throw e;
        }
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }
}
