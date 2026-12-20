package com.experio.ai.resume;

import com.experio.ai.chat.Citation;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * What the API returns. The extracted resume text is never sent back: the user has their own file,
 * and every response that does not carry it is one fewer copy of personal data on the wire.
 */
final class ResumeResponses {

    private ResumeResponses() {
    }

    record Target(String role, String company, String jobDescription) {
    }

    /**
     * Full analysis. While PENDING / PROCESSING, {@code report} is null: poll until COMPLETED or FAILED.
     *
     * @param errorCode why it failed (FAILED only): AI_UNAVAILABLE, INVALID_AI_OUTPUT or ABANDONED
     */
    record Analysis(UUID id, ResumeAnalysis.Status status, String fileName, Target target, ResumeReport report,
                    List<Citation> citedPosts, String errorCode, Instant createdAt, Instant completedAt) {

        static Analysis from(ResumeAnalysis a) {
            boolean failed = a.status() == ResumeAnalysis.Status.FAILED;
            return new Analysis(a.id(), a.status(), a.fileName(),
                    new Target(a.targetRole(), a.targetCompany(), a.jobDescription()),
                    a.report(), a.citedPosts(), failed ? a.errorCode() : null, a.createdAt(), a.completedAt());
        }
    }

    /** One line in the history list. */
    record Summary(UUID id, ResumeAnalysis.Status status, String fileName, String targetRole, String targetCompany,
                   Integer overallScore, Instant createdAt, Instant completedAt) {

        static Summary from(ResumeAnalysis a) {
            return new Summary(a.id(), a.status(), a.fileName(), a.targetRole(), a.targetCompany(),
                    a.report() == null ? null : a.report().scores().overall(), a.createdAt(), a.completedAt());
        }
    }

    record Page(List<Summary> items, String nextCursor) {
    }
}
