package com.experio.core.common.web;

import com.experio.core.common.error.PreconditionRequiredException;
import com.experio.core.common.error.StaleVersionException;

/**
 * Optimistic concurrency over HTTP: GET returns {@code ETag: "<version>"}, a write must send it back
 * in {@code If-Match}. Shared by every resource that supports conditional updates.
 */
public final class ETags {

    private ETags() {
    }

    public static String of(long version) {
        return "\"" + version + "\"";
    }

    /**
     * Accepts {@code "3"} or the weak form {@code W/"3"}.
     *
     * @throws PreconditionRequiredException (428) when the header is missing
     * @throws StaleVersionException         (412) when it cannot be one of our versions
     */
    public static long parseIfMatch(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new PreconditionRequiredException();
        }
        String value = ifMatch.trim();
        if (value.startsWith("W/")) {
            value = value.substring(2);
        }
        value = value.replace("\"", "");
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw new StaleVersionException("Unparseable If-Match header: " + ifMatch);
        }
    }
}
