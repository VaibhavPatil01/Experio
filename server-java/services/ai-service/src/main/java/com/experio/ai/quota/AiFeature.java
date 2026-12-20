package com.experio.ai.quota;

/** AI features with their own daily quota. */
public enum AiFeature {

    CHAT("chat", "AI answers"),
    RESUME("resume", "resume analyses"),
    GUEST_CHAT("guest-chat", "AI answers without an account");

    private final String key;
    private final String label;

    AiFeature(String key, String label) {
        this.key = key;
        this.label = label;
    }

    /** For messages: "You have used today's 20 AI answers." */
    public String label() {
        return label;
    }

    /** Name in configuration ({@code experio.ai.quota.daily-limits.<key>}) and in Redis keys. */
    public String key() {
        return key;
    }
}
