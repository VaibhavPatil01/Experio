package com.experio.ai.chat;

import java.util.List;

/** Same page shape as the other services' lists: {@code nextCursor} is null on the last page. */
final class ChatPages {

    private ChatPages() {
    }

    record SessionPage(List<ChatSessionResponse> items, String nextCursor) {
    }

    /** Oldest first within the page; {@code nextCursor} loads the page of OLDER messages ("scroll up"). */
    record MessagePage(List<ChatMessageResponse> items, String nextCursor) {
    }
}
