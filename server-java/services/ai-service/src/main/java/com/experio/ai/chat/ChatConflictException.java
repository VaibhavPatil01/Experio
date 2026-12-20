package com.experio.ai.chat;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** 409: the request is valid but does not fit the conversation's current state. */
class ChatConflictException extends ErrorResponseException {

    private ChatConflictException(String code, String detail) {
        super(HttpStatus.CONFLICT, problem(code, detail), null);
    }

    static ChatConflictException notRegeneratable() {
        return new ChatConflictException("CHAT_ANSWER_NOT_REGENERATABLE",
                "Only the latest answer of a conversation can be regenerated.");
    }

    private static ProblemDetail problem(String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, detail);
        problem.setTitle("Conflict");
        problem.setProperty("code", code);
        return problem;
    }
}
