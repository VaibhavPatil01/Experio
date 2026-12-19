package com.experio.ai.quota;

/** AI features with their own daily quota. The resume analyzer will get its own entry. */
public enum AiFeature {

    CHAT("chat");

    private final String key;

    AiFeature(String key) {
        this.key = key;
    }

    /** Name in configuration ({@code experio.ai.quota.daily-limits.<key>}) and in Redis keys. */
    public String key() {
        return key;
    }
}
