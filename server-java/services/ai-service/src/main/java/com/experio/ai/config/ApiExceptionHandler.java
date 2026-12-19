package com.experio.ai.config;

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

/**
 * A dependency outage (Gemini, Qdrant) is 503 Service Unavailable with Retry-After, not a generic 500:
 * the request was fine, the client may simply try again, and monitoring can tell "we are broken" from
 * "a provider is down". The cause is logged, never sent to the client.
 */
@RestControllerAdvice
class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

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
}
