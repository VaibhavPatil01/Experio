package com.experio.ai.resume;

import com.experio.ai.chat.Citation;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One analysis of one resume against one target, and at the same time one job in the queue.
 *
 * @param attempts how often a worker claimed it; also the fencing token for saving the result
 * @param quotaKey the quota use that paid for it (refunded if it finally fails)
 */
record ResumeAnalysis(
        UUID id,
        UUID userId,
        Status status,
        String fileName,
        String resumeSha256,
        String resumeText,
        String targetRole,
        String targetCompany,
        String jobDescription,
        String inputFingerprint,
        ResumeReport report,
        List<Citation> citedPosts,
        String errorCode,
        int attempts,
        Instant leaseUntil,
        String quotaKey,
        Instant createdAt,
        Instant updatedAt,
        Instant completedAt
) {

    enum Status { PENDING, PROCESSING, COMPLETED, FAILED }

    /** Why an analysis failed; shown to the client as a code, never the raw exception. */
    enum ErrorCode {
        /** Gemini failed or timed out on every attempt. */
        AI_UNAVAILABLE,
        /** Gemini answered, but not with a usable report. */
        INVALID_AI_OUTPUT,
        /** A worker died with the job (crash, redeploy) on its last attempt. */
        ABANDONED
    }
}
