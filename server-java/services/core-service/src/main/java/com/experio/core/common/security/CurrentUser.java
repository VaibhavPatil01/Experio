package com.experio.core.common.security;

import com.experio.core.auth.AccessTokenService;
import com.experio.core.user.Role;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;
import java.util.UUID;

/**
 * The caller of a request, taken from the verified access token.
 * Services receive this instead of a Spring Security type, which keeps them easy to unit test.
 */
public record CurrentUser(UUID id, boolean admin) {

    public static CurrentUser from(Jwt jwt) {
        List<String> roles = jwt.getClaimAsStringList(AccessTokenService.ROLES_CLAIM);
        boolean admin = roles != null && roles.contains(Role.ADMIN.name());
        return new CurrentUser(UUID.fromString(jwt.getSubject()), admin);
    }

    /** For endpoints that are public but behave differently for a logged-in caller. */
    public static CurrentUser fromNullable(Jwt jwt) {
        return jwt == null ? null : from(jwt);
    }
}
