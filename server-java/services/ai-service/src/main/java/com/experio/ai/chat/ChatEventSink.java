package com.experio.ai.chat;

/**
 * Where the events of one streamed answer go. In production an SSE connection
 * ({@link SseChatEventSink}); in tests anything, e.g. a sink that "disconnects" after a few events.
 */
interface ChatEventSink {

    /** @return false when the reader is gone (disconnected, timed out): stop producing */
    boolean send(String event, Object data);

    /** Ends the stream normally. */
    void complete();
}
