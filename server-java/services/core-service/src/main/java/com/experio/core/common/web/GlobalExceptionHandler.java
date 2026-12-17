package com.experio.core.common.web;

import com.experio.core.common.error.ApiException;
import com.experio.core.common.error.ErrorCode;
import com.experio.core.common.error.ProblemDetails;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Translates exceptions into RFC 9457 problem responses.
 * <p>
 * Business errors extend {@link ApiException}, so new error types only need a new {@link ErrorCode}
 * entry, not a new handler method. Standard Spring MVC errors are handled by the base class.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler(ApiException.class)
    ProblemDetail handleApiException(ApiException ex) {
        return ProblemDetails.of(ex.getErrorCode());
    }

    /**
     * Two writers passed the If-Match check at the same moment; Hibernate's @Version check at
     * commit ("UPDATE ... WHERE version = ?" touched 0 rows) caught the second one.
     */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    ProblemDetail handleOptimisticLock(OptimisticLockingFailureException ex) {
        return ProblemDetails.of(ErrorCode.STALE_VERSION);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {

        Map<String, String> errors = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors()
                .forEach(error -> errors.putIfAbsent(error.getField(), error.getDefaultMessage()));

        ProblemDetail problem = ex.getBody();
        problem.setDetail(ErrorCode.VALIDATION_FAILED.detail());
        problem.setProperty(ProblemDetails.CODE_PROPERTY, ErrorCode.VALIDATION_FAILED.name());
        problem.setProperty("errors", errors);

        return handleExceptionInternal(ex, problem, headers, status, request);
    }
}
