package com.experio.core.common.error;

/** An update was sent without the If-Match version header. Maps to 428 (RFC 6585). */
public class PreconditionRequiredException extends ApiException {

    public PreconditionRequiredException() {
        super(ErrorCode.PRECONDITION_REQUIRED, "If-Match header is missing");
    }
}
