package com.experio.ai.resume;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** The uploaded file cannot be used. Checked in the request, before any quota or Gemini call. */
class ResumeFileException extends ErrorResponseException {

    private ResumeFileException(HttpStatus status, String code, String detail) {
        super(status, problem(status, code, detail), null);
    }

    /** 415: neither a PDF nor a DOCX, whatever the file name or Content-Type claims. */
    static ResumeFileException unsupportedType() {
        return new ResumeFileException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "RESUME_TYPE_UNSUPPORTED",
                "Upload your resume as a PDF or DOCX file.");
    }

    /** 422: the right type, but no usable text in it. */
    static ResumeFileException unreadable(String detail) {
        return new ResumeFileException(HttpStatus.UNPROCESSABLE_CONTENT, "RESUME_UNREADABLE", detail);
    }

    private static ProblemDetail problem(HttpStatus status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle("Resume not usable");
        problem.setProperty("code", code);
        return problem;
    }
}
