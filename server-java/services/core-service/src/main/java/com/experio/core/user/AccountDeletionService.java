package com.experio.core.user;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Deletes an account for good ("right to erasure").
 * <p>
 * <b>In this service</b> one DELETE does it all; the foreign keys decide what happens to the rest:
 * <ul>
 *   <li>Gone with the user (ON DELETE CASCADE): profile, refresh tokens (every session ends),
 *       verification tokens, votes and bookmarks. Database triggers lower the vote counters of the
 *       affected posts and comments in the same transaction.</li>
 *   <li>Kept, without the author (ON DELETE SET NULL): posts and comments. Others' discussions stay
 *       readable and show "Deleted user"; nothing in them points to the person any more.</li>
 * </ul>
 * <b>In other services</b> the data is erased when they receive {@link UserDeletedEvent}. The event is
 * written to the outbox in the same transaction as the DELETE: either both happen or neither, so an
 * account can never be deleted here while its data silently stays elsewhere.
 * <p>
 * The access token stays valid until it expires (at most 15 minutes, it is stateless). This service
 * refuses it from now on (the user does not exist), and ai-service / notification-service keep a
 * tombstone of deleted users, so nothing new is stored for them in that window.
 */
@Service
public class AccountDeletionService {

    private static final Logger log = LoggerFactory.getLogger(AccountDeletionService.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher events;

    AccountDeletionService(UserRepository userRepository, PasswordEncoder passwordEncoder,
                           ApplicationEventPublisher events) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.events = events;
    }

    /**
     * @param rawPassword asked again, although the request is authenticated: a stolen or forgotten-open
     *                    session alone must not be enough to destroy an account
     */
    @Transactional
    public void deleteAccount(UUID userId, String rawPassword) {
        User user = userRepository.findById(userId).orElseThrow(() -> new UserNotFoundException(userId));
        if (user.getPasswordHash() == null || !passwordEncoder.matches(rawPassword, user.getPasswordHash())) {
            throw new PasswordConfirmationFailedException();
        }

        events.publishEvent(new UserDeletedEvent(userId));
        userRepository.delete(user);
        // Run the DELETE (and its cascades) now, inside this method: a failure surfaces here, not at commit
        userRepository.flush();
        log.info("Account {} deleted", userId);
    }
}
