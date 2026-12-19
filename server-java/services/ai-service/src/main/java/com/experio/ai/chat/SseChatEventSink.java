package com.experio.ai.chat;

import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;

/**
 * Server-Sent Events over one HTTP response: {@code event: delta\ndata: {"text":"..."}\n\n}.
 * <p>
 * The reader is considered gone as soon as a write fails (the browser closed the connection: tab closed,
 * "stop" pressed) or the emitter timed out. Sending then returns false instead of throwing, so the
 * responder can stop asking Gemini for more tokens nobody will read.
 */
final class SseChatEventSink implements ChatEventSink {

    private final SseEmitter emitter;
    private volatile boolean closed;

    SseChatEventSink(SseEmitter emitter) {
        this.emitter = emitter;
        emitter.onTimeout(() -> closed = true);
        emitter.onError(error -> closed = true);
        emitter.onCompletion(() -> closed = true);
    }

    @Override
    public boolean send(String event, Object data) {
        if (closed) {
            return false;
        }
        try {
            emitter.send(SseEmitter.event().name(event).data(data, MediaType.APPLICATION_JSON));
            return true;
        } catch (IOException | IllegalStateException e) {
            // IOException: the client disconnected. IllegalStateException: the emitter already completed.
            closed = true;
            return false;
        }
    }

    @Override
    public void complete() {
        if (!closed) {
            closed = true;
            emitter.complete();
        }
    }
}
