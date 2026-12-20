package com.experio.ai.resume;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/** Tuning of the resume analyzer (see application.yaml for what each value means). */
@ConfigurationProperties("experio.ai.resume")
public record ResumeProperties(
        int minTextChars,
        int maxTextChars,
        int maxPdfPages,
        int sources,
        float sourceMinSimilarity,
        int sourcesMaxChars,
        int workerConcurrency,
        Duration pollInterval,
        Duration lease,
        Duration callTimeout,
        int maxAttempts,
        Duration retryDelay,
        Duration reuseWindow
) {

    public ResumeProperties {
        if (callTimeout.compareTo(lease) >= 0) {
            // Otherwise a job could still be running when its lease expires and another worker retries it
            throw new IllegalArgumentException("call-timeout must be shorter than lease");
        }
    }
}
