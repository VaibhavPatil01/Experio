package com.experio.ai.config;

import com.experio.ai.privacy.AccountDeletedException;
import com.experio.ai.quota.QuotaExceededException;
import com.experio.ai.search.AiUnavailableException;
import com.experio.ai.vector.VectorStoreUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Clock;
import java.time.Duration;

/**
 * A dependency outage (Gemini, Qdrant) is 503 Service Unavailable with Retry-After, not a generic 500:
 * the request was fine, the client may simply try again, and monitoring can tell "we are broken" from
 * "a provider is down". The cause is logged, never sent to the client.
 */
@RestControllerAdvice
class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    private final Clock clock;

    ApiExceptionHandler(Clock clock) {
        this.clock = clock;
    }

    @ExceptionHandler({AiUnavailableException.class, VectorStoreUnavailableException.class})
    ResponseEntity<ProblemDetail> unavailable(RuntimeException e) {
        log.warn("AI dependency unavailable: {}", e.getMessage(), e);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "AI features are temporarily unavailable. Please try again in a moment.");
        problem.setTitle("AI unavailable");
        problem.setProperty("code", "AI_UNAVAILABLE");
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, "30")
                .body(problem);
    }

    /** 429 like a rate limit, but per day: Retry-After says how many seconds until the quota resets. */
    @ExceptionHandler(QuotaExceededException.class)
    ResponseEntity<ProblemDetail> quotaExceeded(QuotaExceededException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS,
                "You have used today's " + e.limit() + " " + e.feature().label() + ". The quota resets at midnight UTC.");
        problem.setTitle("Daily AI quota used up");
        problem.setProperty("code", "DAILY_AI_QUOTA_EXCEEDED");
        problem.setProperty("limit", e.limit());
        problem.setProperty("resetsAt", e.resetsAt().toString());
        long seconds = Math.max(1, Duration.between(clock.instant(), e.resetsAt()).toSeconds());
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(seconds))
                .body(problem);
    }

    /**
     * 401 like an expired token (with the RFC 6750 header): the client tries to refresh the session,
     * which core-service refuses for a deleted account, and logs out.
     */
    @ExceptionHandler(AccountDeletedException.class)
    ResponseEntity<ProblemDetail> accountDeleted() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, "This account has been deleted.");
        problem.setTitle("Account deleted");
        problem.setProperty("code", "ACCOUNT_DELETED");
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer error=\"invalid_token\", error_description=\"The account was deleted\"")
                .body(problem);
    }
}
