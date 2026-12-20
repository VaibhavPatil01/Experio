package com.experio.ai.chat;

import com.experio.ai.quota.AiQuota;
import com.experio.ai.quota.QuotaReservation;
import com.experio.ai.search.PostSearchService;
import com.experio.ai.search.RetrievedPost;
import com.experio.ai.users.UserIndex;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import reactor.core.publisher.Signal;

import java.time.Clock;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Produces one answer: the RAG pipeline.
 * <ol>
 *   <li><b>Retrieve</b>: posts similar to the question (Qdrant), the user's profile, recent messages.</li>
 *   <li><b>Augment</b>: build the prompt ({@link ChatPromptBuilder}).</li>
 *   <li><b>Generate</b>: stream Gemini's answer to the reader piece by piece (SSE).</li>
 *   <li>Map "[Source n]" to real posts ({@link CitationExtractor}), save the answer, update memory.</li>
 * </ol>
 * Events: {@code start} (question saved), {@code delta}* (pieces of text), then {@code done} (the saved
 * answer with citations) or {@code error}.
 * <p>
 * <b>Graceful degradation:</b> if retrieval fails (Qdrant down), the answer is still produced, just
 * without sources. Only the model itself is essential.
 */
@Service
class ChatResponder {

    private static final Logger log = LoggerFactory.getLogger(ChatResponder.class);

    static final String START = "start";
    static final String DELTA = "delta";
    static final String DONE = "done";
    static final String ERROR = "error";

    private final PostSearchService search;
    private final UserIndex users;
    private final ChatSessionRepository sessions;
    private final ChatMessageRepository messages;
    private final ChatModel chatModel;
    private final AiQuota quota;
    private final ConversationSummarizer summarizer;
    private final ChatProperties properties;
    private final TransactionTemplate transaction;
    private final Clock clock;

    ChatResponder(PostSearchService search, UserIndex users, ChatSessionRepository sessions,
                  ChatMessageRepository messages, ChatModel chatModel, AiQuota quota,
                  ConversationSummarizer summarizer, ChatProperties properties,
                  TransactionTemplate transaction, Clock clock) {
        this.search = search;
        this.users = users;
        this.sessions = sessions;
        this.messages = messages;
        this.chatModel = chatModel;
        this.quota = quota;
        this.summarizer = summarizer;
        this.properties = properties;
        this.transaction = transaction;
        this.clock = clock;
    }

    record Started(UUID sessionId, ChatMessageResponse question, int quotaRemaining) {
    }

    record Delta(String text) {
    }

    record Done(ChatMessageResponse answer) {
    }

    /** @param partialAnswer what was saved before the failure, or null if nothing was produced */
    record Failed(String code, String detail, ChatMessageResponse partialAnswer) {
    }

    /** Never throws: every failure ends the stream with an {@code error} event. */
    void answer(ChatTurn turn, ChatEventSink sink) {
        try {
            respond(turn, sink);
        } catch (RuntimeException e) {
            log.error("Chat answer for session {} failed", turn.session().id(), e);
            sink.send(ERROR, new Failed("INTERNAL_ERROR", "Something went wrong. Please try again.", null));
            sink.complete();
        }
    }

    private void respond(ChatTurn turn, ChatEventSink sink) {
        long start = System.nanoTime();
        UUID sessionId = turn.session().id();
        if (!sink.send(START, new Started(sessionId, ChatMessageResponse.from(turn.question()), turn.reservation().remaining()))) {
            quota.release(turn.reservation()); // gone before anything was produced
            return;
        }

        ChatPromptBuilder.ChatPrompt prompt = buildPrompt(turn);
        long retrievalMs = millisSince(start);

        Streamed streamed = stream(prompt.prompt(), sink);

        if (streamed.text().isBlank()) {
            // Nothing produced (model down, timed out, blocked the answer, or the reader left at once):
            // the use is refunded, and there is nothing to save
            quota.release(turn.reservation());
            if (streamed.outcome() != ChatMessage.Status.STOPPED) {
                sink.send(ERROR, new Failed("AI_UNAVAILABLE", "The assistant could not answer right now. Please try again.", null));
                sink.complete();
            }
            log.info("Chat session {}: no answer ({}), retrieval {} ms", sessionId, streamed.outcome(), retrievalMs);
            return;
        }

        List<Citation> citations = CitationExtractor.extract(streamed.text(), prompt.sources());
        ChatMessage answer = save(sessionId, streamed, citations);

        switch (streamed.outcome()) {
            case COMPLETED -> sink.send(DONE, new Done(ChatMessageResponse.from(answer)));
            case FAILED -> sink.send(ERROR, new Failed("AI_UNAVAILABLE",
                    "The answer was interrupted. Please try again.", ChatMessageResponse.from(answer)));
            case STOPPED -> { /* nobody is listening any more */ }
        }
        sink.complete();
        log.info("Chat session {}: {} in {} ms (retrieval {} ms, first token {} ms), {} sources, {} citations",
                sessionId, streamed.outcome(), millisSince(start), retrievalMs, streamed.firstTokenMs(),
                prompt.sources().size(), citations.size());

        // After the stream is closed: the reader does not wait for this
        summarizer.summarizeIfDue(sessionId);
    }

    record GuestStarted(int quotaRemaining) {
    }

    record GuestAnswer(String content, List<Citation> citations) {
    }

    /**
     * A guest's question (no account): the same retrieval and model, but nothing is stored. The
     * conversation lives in the browser, which sends the recent messages along. Never throws.
     */
    void answerGuest(String question, List<ChatMessage> history, QuotaReservation reservation, ChatEventSink sink) {
        try {
            if (!sink.send(START, new GuestStarted(reservation.remaining()))) {
                quota.release(reservation);
                return;
            }
            ChatPromptBuilder.ChatPrompt prompt = ChatPromptBuilder.build(null, null, history, sourcesFor(question),
                    properties.sourcesMaxChars(), question);
            Streamed streamed = stream(prompt.prompt(), sink);
            if (streamed.text().isBlank()) {
                quota.release(reservation);
                if (streamed.outcome() != ChatMessage.Status.STOPPED) {
                    sink.send(ERROR, new Failed("AI_UNAVAILABLE", "The assistant could not answer right now. Please try again.", null));
                    sink.complete();
                }
                return;
            }
            switch (streamed.outcome()) {
                case COMPLETED -> sink.send(DONE, new GuestAnswer(streamed.text(),
                        CitationExtractor.extract(streamed.text(), prompt.sources())));
                case FAILED -> sink.send(ERROR, new Failed("AI_UNAVAILABLE", "The answer was interrupted. Please try again.", null));
                case STOPPED -> { /* nobody is listening any more */ }
            }
            sink.complete();
        } catch (RuntimeException e) {
            log.error("Guest chat answer failed", e);
            sink.send(ERROR, new Failed("INTERNAL_ERROR", "Something went wrong. Please try again.", null));
            sink.complete();
        }
    }

    private ChatPromptBuilder.ChatPrompt buildPrompt(ChatTurn turn) {
        ChatSession session = turn.session();
        ChatMessage question = turn.question();
        List<ChatMessage> history = messages.recent(session.id(), session.summarizedThrough(), question.seq(),
                properties.historyMessages());
        return ChatPromptBuilder.build(session.summary(), profileOf(session.userId()), history,
                sourcesFor(question.content()), properties.sourcesMaxChars(), question.content());
    }

    private List<RetrievedPost> sourcesFor(String question) {
        try {
            return search.retrieve(question, properties.sources(), properties.sourceMinSimilarity());
        } catch (RuntimeException e) {
            log.warn("Retrieval failed, answering without sources: {}", e.getMessage());
            return List.of();
        }
    }

    private String profileOf(UUID userId) {
        try {
            return users.profileText(userId).orElse(null);
        } catch (RuntimeException e) {
            log.warn("Profile lookup failed, answering without it: {}", e.getMessage());
            return null;
        }
    }

    private record Streamed(String text, ChatMessage.Status outcome, String model,
                            Integer promptTokens, Integer completionTokens, long firstTokenMs) {
    }

    /**
     * Pulls Gemini's answer piece by piece and forwards each piece at once.
     * <p>
     * {@code toStream()} turns the reactive Flux into a blocking Java Stream: simple on a virtual thread.
     * Closing it (try-with-resources, also on {@code break}) cancels the Flux, which aborts the HTTP call
     * to Gemini: a reader who left stops costing tokens.
     */
    private Streamed stream(Prompt prompt, ChatEventSink sink) {
        long start = System.nanoTime();
        long firstTokenMs = -1;
        StringBuilder text = new StringBuilder();
        String model = null;
        Integer promptTokens = null;
        Integer completionTokens = null;
        ChatMessage.Status outcome = ChatMessage.Status.COMPLETED;

        try (Stream<Signal<ChatResponse>> signals = chatModel.stream(prompt)
                // No new piece for this long = Gemini hangs: give up instead of holding the stream open
                .timeout(properties.streamIdleTimeout())
                // The error becomes an ordinary element at its place in the sequence. Without this, the
                // blocking iterator throws as soon as the error arrives and drops pieces still buffered
                // before it: text the model did write would be lost.
                .materialize()
                .toStream()) {
            Iterator<Signal<ChatResponse>> iterator = signals.iterator();
            while (iterator.hasNext()) {
                Signal<ChatResponse> signal = iterator.next();
                if (signal.isOnError()) {
                    log.warn("Chat model failed after {} characters: {}", text.length(), String.valueOf(signal.getThrowable()));
                    outcome = ChatMessage.Status.FAILED;
                    break;
                }
                if (!signal.isOnNext()) {
                    continue; // completion
                }
                ChatResponse chunk = signal.get();
                Usage usage = chunk.getMetadata().getUsage();
                if (usage != null && usage.getPromptTokens() != null && usage.getPromptTokens() > 0) {
                    promptTokens = usage.getPromptTokens();
                    completionTokens = usage.getCompletionTokens();
                }
                if (chunk.getMetadata().getModel() != null && !chunk.getMetadata().getModel().isBlank()) {
                    model = chunk.getMetadata().getModel();
                }
                String piece = chunk.getResult() == null ? null : chunk.getResult().getOutput().getText();
                if (piece == null || piece.isEmpty()) {
                    continue;
                }
                if (firstTokenMs < 0) {
                    firstTokenMs = millisSince(start);
                }
                text.append(piece);
                if (!sink.send(DELTA, new Delta(piece))) {
                    outcome = ChatMessage.Status.STOPPED;
                    break;
                }
            }
        } catch (RuntimeException e) {
            log.warn("Chat model failed after {} characters: {}", text.length(), e.toString());
            outcome = ChatMessage.Status.FAILED;
        }
        return new Streamed(text.toString(), outcome, model, promptTokens, completionTokens, firstTokenMs);
    }

    private ChatMessage save(UUID sessionId, Streamed streamed, List<Citation> citations) {
        return transaction.execute(status -> {
            ChatMessage saved = messages.insert(ChatMessage.answer(sessionId, streamed.text(), streamed.outcome(),
                    citations, streamed.model(), streamed.promptTokens(), streamed.completionTokens(), clock.instant()));
            sessions.touch(sessionId, saved.createdAt(), null);
            sessions.addUsage(sessionId, nullToZero(streamed.promptTokens()), nullToZero(streamed.completionTokens()));
            return saved;
        });
    }

    private static long nullToZero(Integer value) {
        return value == null ? 0 : value;
    }

    private static long millisSince(long nanoStart) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - nanoStart);
    }
}
