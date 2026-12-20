package com.experio.ai.chat;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * 404 for a conversation or answer that does not exist <i>or belongs to someone else</i>. Deliberately
 * the same answer for both: a 403 would confirm that the guessed id exists.
 */
class ChatNotFoundException extends ErrorResponseException {

    private ChatNotFoundException(String code, String detail) {
        super(HttpStatus.NOT_FOUND, problem(code, detail), null);
    }

    static ChatNotFoundException session() {
        return new ChatNotFoundException("CHAT_SESSION_NOT_FOUND", "This conversation does not exist.");
    }

    static ChatNotFoundException answer() {
        return new ChatNotFoundException("CHAT_MESSAGE_NOT_FOUND", "This conversation has no such answer.");
    }

    private static ProblemDetail problem(String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, detail);
        problem.setTitle("Not found");
        problem.setProperty("code", code);
        return problem;
    }
}
