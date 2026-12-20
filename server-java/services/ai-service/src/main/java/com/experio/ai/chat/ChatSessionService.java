package com.experio.ai.chat;

import com.experio.ai.privacy.DeletedUsers;
import com.experio.ai.quota.AiFeature;
import com.experio.ai.quota.AiQuota;
import com.experio.ai.quota.QuotaReservation;
import com.experio.ai.web.Cursors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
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
    static final Duration BIN_RETENTION = Duration.ofDays(30);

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

    /** Into the bin: restorable for {@link #BIN_RETENTION}, then {@link ChatBinPurger} removes it for good. */
    void delete(UUID userId, UUID sessionId) {
        if (!sessions.delete(sessionId, userId, clock.instant())) {
            throw ChatNotFoundException.session();
        }
    }

    ChatSession restore(UUID userId, UUID sessionId) {
        return sessions.restore(sessionId, userId, clock.instant().minus(BIN_RETENTION))
                .orElseThrow(ChatNotFoundException::session);
    }

    /**
     * Saves a conversation held by the browser (a guest chats without an account, the history lives
     * in localStorage) as a normal conversation, once the guest has signed in. No model call, no quota.
     */
    ChatSession importConversation(UUID userId, String title, List<ImportedMessage> imported) {
        deletedUsers.requireActive(userId);
        Instant now = clock.instant();
        String firstQuestion = imported.stream().filter(m -> m.role() == ChatMessage.Role.USER)
                .map(ImportedMessage::content).findFirst().orElse(null);
        ChatSession session = new ChatSession(UUID.randomUUID(), userId, blankToNull(title), false, null, 0, now, now);
        transaction.executeWithoutResult(status -> {
            sessions.insert(session);
            for (ImportedMessage message : imported) {
                messages.insert(message.role() == ChatMessage.Role.USER
                        ? ChatMessage.question(session.id(), message.content().strip(), now)
                        : ChatMessage.answer(session.id(), message.content().strip(), ChatMessage.Status.COMPLETED,
                                List.of(), null, null, null, now));
            }
            sessions.touch(session.id(), now, firstQuestion == null ? null : ChatTitles.fromFirstMessage(firstQuestion));
        });
        return get(userId, session.id());
    }

    record ImportedMessage(ChatMessage.Role role, String content) {
    }

    /**
     * "Regenerate": the latest answer is removed and its question answered again. Only the latest, so
     * the conversation stays a straight line (no branches of alternative answers to keep apart), and
     * only one not yet folded into the summary.
     */
    ChatTurn beginRegenerate(UUID userId, UUID sessionId, UUID answerId) {
        ChatSession session = get(userId, sessionId);
        ChatMessage latest = messages.latest(sessionId).orElseThrow(ChatNotFoundException::answer);
        if (!latest.id().equals(answerId) || latest.role() != ChatMessage.Role.ASSISTANT
                || latest.seq() <= session.summarizedThrough()) {
            throw ChatConflictException.notRegeneratable();
        }
        ChatMessage question = messages.questionBefore(sessionId, latest.seq())
                .orElseThrow(ChatConflictException::notRegeneratable);

        QuotaReservation reservation = quota.reserve(userId, AiFeature.CHAT);
        try {
            // Two clicks at once: only the one that really deletes the answer goes on
            if (!messages.delete(sessionId, answerId)) {
                throw ChatConflictException.notRegeneratable();
            }
            return new ChatTurn(session, question, reservation);
        } catch (RuntimeException e) {
            quota.release(reservation);
            throw e;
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
