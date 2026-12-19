package com.experio.ai.chat;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Tuning of the RAG chat (see application.yaml for what each value means).
 */
@ConfigurationProperties("experio.ai.chat")
public record ChatProperties(
        int sources,
        float sourceMinSimilarity,
        int sourcesMaxChars,
        int historyMessages,
        int summaryTrigger,
        int summaryKeepRecent,
        Duration streamIdleTimeout,
        Duration streamTimeout
) {

    public ChatProperties {
        if (summaryKeepRecent >= summaryTrigger) {
            // Otherwise a summary would never fold anything in, and would be requested after every answer
            throw new IllegalArgumentException("summary-keep-recent must be smaller than summary-trigger");
        }
    }
}
