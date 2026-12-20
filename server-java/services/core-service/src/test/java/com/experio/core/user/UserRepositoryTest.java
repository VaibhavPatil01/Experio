package com.experio.core.user;

import com.experio.core.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@Import(TestcontainersConfiguration.class)
class UserRepositoryTest {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TestEntityManager entityManager;

    @Test
    void save_generatesUuidV7_normalizesEmail_andFillsDefaults() {
        // Act
        User saved = userRepository.saveAndFlush(new User("  Vaibhav@Example.COM ", "Vaibhav"));

        // Assert
        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getId().version()).isEqualTo(7);
        assertThat(saved.getEmail()).isEqualTo("vaibhav@example.com");
        assertThat(saved.getRole()).isEqualTo(Role.USER);
        assertThat(saved.isEmailVerified()).isFalse();
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getVersion()).isZero();
    }

    @Test
    void findByEmail_returnsUser_whenEmailExists() {
        // Arrange
        userRepository.saveAndFlush(new User("a@example.com", "Alice"));
        entityManager.clear();

        // Act
        Optional<User> found = userRepository.findByEmail("a@example.com");

        // Assert
        assertThat(found).isPresent();
        assertThat(found.get().getDisplayName()).isEqualTo("Alice");
    }

    @Test
    void existsByEmail_returnsFalse_whenEmailDoesNotExist() {
        assertThat(userRepository.existsByEmail("nobody@example.com")).isFalse();
    }

    @Test
    void save_throws_whenEmailAlreadyExists() {
        // Arrange
        userRepository.saveAndFlush(new User("dup@example.com", "First"));

        // Act + Assert
        assertThatThrownBy(() -> userRepository.saveAndFlush(new User("dup@example.com", "Second")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void equals_treatsALazyProxyAndTheLoadedEntityOfTheSameRowAsEqual() {
        User saved = userRepository.saveAndFlush(new User("proxy@example.com", "Proxy"));
        entityManager.clear();

        User proxy = userRepository.getReferenceById(saved.getId()); // uninitialized Hibernate proxy
        entityManager.clear();
        User loaded = userRepository.findById(saved.getId()).orElseThrow();

        // equals() must read other.getId(): a proxy's own fields are never populated
        assertThat(loaded).isNotSameAs(proxy).isEqualTo(proxy);
    }
}
