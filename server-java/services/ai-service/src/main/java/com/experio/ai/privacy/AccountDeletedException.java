package com.experio.ai.privacy;

/**
 * The caller's token is still valid (it lives up to 15 minutes) but their account was deleted.
 * Answered with 401: the client then tries to refresh the session, which fails, and logs out.
 */
public class AccountDeletedException extends RuntimeException {

    public AccountDeletedException() {
        super("The account was deleted");
    }
}
