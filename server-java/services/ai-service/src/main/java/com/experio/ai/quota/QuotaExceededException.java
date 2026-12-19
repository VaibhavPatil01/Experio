package com.experio.ai.quota;

import java.time.Instant;

/** The user has used up today's allowance of an AI feature. Answered with 429 and Retry-After. */
public class QuotaExceededException extends RuntimeException {

    private final AiFeature feature;
    private final int limit;
    private final Instant resetsAt;

    QuotaExceededException(AiFeature feature, int limit, Instant resetsAt) {
        super("Daily " + feature.key() + " quota of " + limit + " used up");
        this.feature = feature;
        this.limit = limit;
        this.resetsAt = resetsAt;
    }

    public AiFeature feature() {
        return feature;
    }

    public int limit() {
        return limit;
    }

    public Instant resetsAt() {
        return resetsAt;
    }
}
