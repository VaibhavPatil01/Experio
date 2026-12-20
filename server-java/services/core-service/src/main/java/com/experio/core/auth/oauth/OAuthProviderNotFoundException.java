package com.experio.core.auth.oauth;

import com.experio.core.common.error.ApiException;
import com.experio.core.common.error.ErrorCode;

/** Unknown provider, or one switched off (no client id configured). */
class OAuthProviderNotFoundException extends ApiException {

    OAuthProviderNotFoundException(String providerId) {
        super(ErrorCode.OAUTH_PROVIDER_NOT_FOUND, "OAuth provider not available: " + providerId);
    }
}
