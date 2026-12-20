package com.experio.core.user;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.AdditionalAnswers.returnsFirstArg;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserRepository userRepository;

    private final PasswordEncoder passwordEncoder = PasswordEncoderFactories.createDelegatingPasswordEncoder();

    private UserService userService;

    @BeforeEach
    void setUp() {
        userService = new UserService(userRepository, passwordEncoder);
    }

    @Test
    void register_hashesPassword_normalizesEmail_andSavesUser() {
        // Arrange
        when(userRepository.existsByEmail("vaibhav@example.com")).thenReturn(false);
        when(userRepository.saveAndFlush(any(User.class))).then(returnsFirstArg());

        // Act
        User user = userService.register(" Vaibhav@Example.com ", "Vaibhav", "S3cret!pass");

        // Assert
        assertThat(user.getEmail()).isEqualTo("vaibhav@example.com");
        assertThat(user.getPasswordHash()).startsWith("{bcrypt}").isNotEqualTo("S3cret!pass");
        assertThat(passwordEncoder.matches("S3cret!pass", user.getPasswordHash())).isTrue();
        verify(userRepository).saveAndFlush(user);
    }

    @Test
    void register_throws_whenEmailAlreadyRegistered() {
        when(userRepository.existsByEmail("taken@example.com")).thenReturn(true);

        assertThatThrownBy(() -> userService.register("taken@example.com", "X", "S3cret!pass"))
                .isInstanceOf(EmailAlreadyRegisteredException.class);

        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void register_throws_whenConcurrentInsertViolatesUniqueConstraint() {
        when(userRepository.existsByEmail("race@example.com")).thenReturn(false);
        when(userRepository.saveAndFlush(any(User.class)))
                .thenThrow(new DataIntegrityViolationException("uq_users_email"));

        assertThatThrownBy(() -> userService.register("race@example.com", "X", "S3cret!pass"))
                .isInstanceOf(EmailAlreadyRegisteredException.class);
    }
}
