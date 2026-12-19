package com.experio.core.profile;

import com.experio.core.common.error.StaleVersionException;
import com.experio.core.user.User;
import com.experio.core.user.UserNotFoundException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

@Service
public class ProfileService {

    private final UserProfileRepository profileRepository;
    private final ProfileStatsRepository statsRepository;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    ProfileService(UserProfileRepository profileRepository, ProfileStatsRepository statsRepository,
                   ApplicationEventPublisher events, Clock clock) {
        this.profileRepository = profileRepository;
        this.statsRepository = statsRepository;
        this.events = events;
        this.clock = clock;
    }

    /**
     * Called by registration, in the same transaction as the user insert: either both rows exist or
     * neither does, so "every user has exactly one profile" always holds.
     */
    @Transactional
    public void createEmptyProfile(User user) {
        profileRepository.save(new UserProfile(user, clock.instant()));
    }

    @Transactional(readOnly = true)
    public MyProfileResponse mine(UUID userId) {
        return MyProfileResponse.from(load(userId));
    }

    /**
     * @param expectedVersion the version the client last saw (from the If-Match header)
     */
    @Transactional
    public MyProfileResponse replaceMine(UUID userId, long expectedVersion, ProfileRequest request) {
        UserProfile profile = load(userId);
        if (profile.getVersion() != expectedVersion) {
            throw new StaleVersionException("Profile of " + userId + " is at version " + profile.getVersion()
                    + ", client sent " + expectedVersion);
        }

        profile.getUser().rename(request.displayName());
        profile.replaceWith(request, clock.instant());
        // Apply now: bumps @Version (re-checked in SQL against concurrent writers) before building the response
        profileRepository.flush();

        events.publishEvent(new ProfileUpdatedEvent(userId, profile.getVersion(), ProfileSnapshot.of(profile)));
        return MyProfileResponse.from(profile);
    }

    /** Unverified accounts have no public profile: they cannot post yet and are often spam sign-ups. */
    @Transactional(readOnly = true)
    public PublicProfileResponse publicProfile(UUID userId) {
        UserProfile profile = load(userId);
        if (!profile.getUser().isEmailVerified()) {
            throw new UserNotFoundException(userId);
        }
        return PublicProfileResponse.from(profile, statsRepository.statsOf(userId));
    }

    private UserProfile load(UUID userId) {
        return profileRepository.findWithUserByUserId(userId).orElseThrow(() -> new UserNotFoundException(userId));
    }
}
