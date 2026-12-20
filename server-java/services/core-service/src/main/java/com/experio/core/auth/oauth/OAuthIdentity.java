package com.experio.core.auth.oauth;

/**
 * Who the provider says the user is.
 *
 * @param subject       the provider's stable user id (Google "sub", GitHub numeric id)
 * @param email         null when the provider has no verified email for the user
 * @param emailVerified the provider confirmed the user owns {@code email}
 */
record OAuthIdentity(String provider, String subject, String email, boolean emailVerified, String name) {
}
