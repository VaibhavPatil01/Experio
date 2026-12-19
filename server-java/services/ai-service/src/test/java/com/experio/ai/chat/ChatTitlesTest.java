package com.experio.ai.chat;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ChatTitlesTest {

    @Test
    void aShortQuestionIsTheTitle_withWhitespaceTidied() {
        assertThat(ChatTitles.fromFirstMessage("  How to prepare\nfor   Amazon?  ")).isEqualTo("How to prepare for Amazon?");
    }

    @Test
    void aLongQuestionIsCutAtAWordBoundary() {
        String title = ChatTitles.fromFirstMessage(
                "What kind of system design questions are asked for SDE-2 roles at product companies in India?");

        assertThat(title).hasSizeLessThanOrEqualTo(ChatTitles.MAX_LENGTH).endsWith("…");
        assertThat(title).isEqualTo("What kind of system design questions are asked for SDE-2…");
    }

    @Test
    void neverSplitsAnEmoji() {
        String title = ChatTitles.fromFirstMessage("x".repeat(58) + "😀😀😀");

        assertThat(title).hasSizeLessThanOrEqualTo(ChatTitles.MAX_LENGTH);
        assertThat(Character.isHighSurrogate(title.charAt(title.length() - 2))).isFalse();
    }
}
