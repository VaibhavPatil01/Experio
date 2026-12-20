package com.experio.core.auth.oauth;

import com.experio.core.auth.RefreshTokenService;
import com.experio.core.profile.ProfileService;
import com.experio.core.user.User;
import com.experio.core.user.UserNotFoundException;
import com.experio.core.user.UserService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Turns a provider identity into an Experio user:
 * <ol>
 *   <li>Seen before (same provider + subject): that user.</li>
 *   <li>Else, a user with the same email: linked, but ONLY because the provider verified the email.
 *       Linking on an unverified email would let anyone who sets that email at some provider take
 *       over the account.</li>
 *   <li>Else: a new user without a password, email already verified, with an empty profile.</li>
 * </ol>
 * <b>Pre-account takeover.</b> Someone can register the victim's email with a password of their own
 * and simply never verify it. When the real owner then signs in with Google, the account is theirs:
 * the unproven password is removed and any session is ended, so the squatter has no way back in.
 */
@Service
class OAuthLoginService {

    private static final int MAX_DISPLAY_NAME = 100;

    private final UserService userService;
    private final ProfileService profileService;
    private final RefreshTokenService refreshTokenService;
    private final JdbcClient jdbc;
    private final Clock clock;

    OAuthLoginService(UserService userService, ProfileService profileService, RefreshTokenService refreshTokenService,
                      JdbcClient jdbc, Clock clock) {
        this.userService = userService;
        this.profileService = profileService;
        this.refreshTokenService = refreshTokenService;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional
    User signIn(OAuthIdentity identity) {
        Optional<UUID> linked = jdbc.sql("SELECT user_id FROM user_identities WHERE provider = :provider AND subject = :subject")
                .param("provider", identity.provider())
                .param("subject", identity.subject())
                .query(UUID.class)
                .optional();
        if (linked.isPresent()) {
            return userService.findById(linked.get()).orElseThrow(() -> new UserNotFoundException(linked.get()));
        }

        if (!identity.emailVerified() || identity.email() == null) {
            throw new OAuthLoginException("email_not_verified",
                    identity.provider() + " account " + identity.subject() + " has no verified email");
        }
        Instant now = clock.instant();
        User user = userService.findByEmail(identity.email())
                .map(existing -> claim(existing, now))
                .orElseGet(() -> create(identity, now));

        jdbc.sql("""
                        INSERT INTO user_identities (provider, subject, user_id) VALUES (:provider, :subject, :userId)
                        ON CONFLICT (provider, subject) DO NOTHING
                        """)
                .param("provider", identity.provider())
                .param("subject", identity.subject())
                .param("userId", user.getId())
                .update();
        return user;
    }

    private User claim(User existing, Instant now) {
        if (!existing.isEmailVerified()) {
            existing.removePassword();
            existing.markEmailVerified(now);
            refreshTokenService.endAllSessions(existing);
        }
        return existing;
    }

    private User create(OAuthIdentity identity, Instant now) {
        User user = userService.registerExternal(identity.email(), displayName(identity), now);
        profileService.createEmptyProfile(user);
        return user;
    }

    private static String displayName(OAuthIdentity identity) {
        String name = identity.name() != null && !identity.name().isBlank()
                ? identity.name().strip()
                : identity.email().substring(0, identity.email().indexOf('@'));
        return name.length() <= MAX_DISPLAY_NAME ? name : name.substring(0, MAX_DISPLAY_NAME);
    }
}
