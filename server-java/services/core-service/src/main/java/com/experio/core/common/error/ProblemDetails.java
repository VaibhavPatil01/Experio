package com.experio.core.common.error;

import org.springframework.http.ProblemDetail;

/**
 * Builds RFC 9457 problem responses from {@link ErrorCode}s so every error has the same shape.
 */
public final class ProblemDetails {

    public static final String CODE_PROPERTY = "code";

    private ProblemDetails() {
    }

    public static ProblemDetail of(ErrorCode errorCode) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(errorCode.status(), errorCode.detail());
        problem.setTitle(errorCode.title());
        problem.setProperty(CODE_PROPERTY, errorCode.name());
        return problem;
    }
}
