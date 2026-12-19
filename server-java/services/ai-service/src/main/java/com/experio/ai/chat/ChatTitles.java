package com.experio.ai.chat;

/**
 * A conversation is named after its first question, cut at a word boundary. No Gemini call for it (the
 * Node app could ask Gemini for a title): one more paid call per chat for a cosmetic detail, and the
 * user can rename it anyway.
 */
final class ChatTitles {

    static final int MAX_LENGTH = 60;

    private ChatTitles() {
    }

    static String fromFirstMessage(String content) {
        String text = content.strip().replaceAll("\\s+", " ");
        if (text.length() <= MAX_LENGTH) {
            return text;
        }
        int cut = text.lastIndexOf(' ', MAX_LENGTH - 1);
        if (cut < MAX_LENGTH / 2) {
            cut = MAX_LENGTH - 1; // one very long word: cut inside it
        }
        if (Character.isHighSurrogate(text.charAt(cut - 1))) {
            cut--; // never split an emoji in half
        }
        return text.substring(0, cut).strip() + "…";
    }
}
