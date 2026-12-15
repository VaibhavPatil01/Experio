package com.experio.core.auth;

import com.experio.core.TestcontainersConfiguration;
import com.experio.core.config.ClockConfig;
import com.experio.core.user.User;
import com.experio.core.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.time.Duration;

import static com.experio.core.auth.TokenPurpose.EMAIL_VERIFICATION;
import static com.experio.core.auth.TokenPurpose.PASSWORD_RESET;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@Import({TestcontainersConfiguration.class, ClockConfig.class, UserTokenService.class})
class UserTokenServiceTest {

    private static final Duration ONE_DAY = Duration.ofDays(1);

    @Autowired
    private UserTokenService userTokenService;

    @Autowired
    private UserTokenRepository userTokenRepository;

    @Autowired
    private UserRepository userRepository;

    private User user;

    @BeforeEach
    void setUp() {
        user = userRepository.saveAndFlush(new User("token@example.com", "Token User"));
    }

    @Test
    void issue_returnsUrlSafeToken_andStoresOnlyItsHash() {
        String rawToken = userTokenService.issue(user, EMAIL_VERIFICATION, ONE_DAY);

        assertThat(rawToken).hasSize(43).matches("[A-Za-z0-9_-]+");
        assertThat(userTokenRepository.findByTokenHashAndPurpose(rawToken, EMAIL_VERIFICATION)).isEmpty();
        assertThat(userTokenRepository.findByTokenHashAndPurpose(SecureTokens.sha256Hex(rawToken), EMAIL_VERIFICATION)).isPresent();
    }

    @Test
    void consume_returnsOwner_andTokenCannotBeReused() {
        String rawToken = userTokenService.issue(user, EMAIL_VERIFICATION, ONE_DAY);

        User owner = userTokenService.consume(rawToken, EMAIL_VERIFICATION);

        assertThat(owner.getId()).isEqualTo(user.getId());
        assertThatThrownBy(() -> userTokenService.consume(rawToken, EMAIL_VERIFICATION))
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void consume_rejectsExpiredToken() {
        String rawToken = userTokenService.issue(user, EMAIL_VERIFICATION, Duration.ZERO);

        assertThatThrownBy(() -> userTokenService.consume(rawToken, EMAIL_VERIFICATION))
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void consume_rejectsTokenIssuedForAnotherPurpose() {
        String resetToken = userTokenService.issue(user, PASSWORD_RESET, ONE_DAY);

        assertThatThrownBy(() -> userTokenService.consume(resetToken, EMAIL_VERIFICATION))
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void consume_rejectsUnknownToken() {
        assertThatThrownBy(() -> userTokenService.consume("does-not-exist", EMAIL_VERIFICATION))
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void issue_revokesPreviousUnusedTokenOfSamePurpose() {
        String first = userTokenService.issue(user, EMAIL_VERIFICATION, ONE_DAY);
        String second = userTokenService.issue(user, EMAIL_VERIFICATION, ONE_DAY);

        assertThatThrownBy(() -> userTokenService.consume(first, EMAIL_VERIFICATION))
                .isInstanceOf(InvalidTokenException.class);
        assertThat(userTokenService.consume(second, EMAIL_VERIFICATION).getId()).isEqualTo(user.getId());
    }
}
