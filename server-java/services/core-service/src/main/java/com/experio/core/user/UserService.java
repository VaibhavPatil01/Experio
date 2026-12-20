package com.experio.core.user;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public UserService(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public User register(String email, String displayName, String rawPassword) {
        String normalizedEmail = User.normalizeEmail(email);

        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new EmailAlreadyRegisteredException(normalizedEmail);
        }

        User user = User.withPassword(normalizedEmail, displayName, passwordEncoder.encode(rawPassword));

        try {
            return userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            // Two concurrent requests can both pass the check above; the UNIQUE constraint is the real guard.
            throw new EmailAlreadyRegisteredException(normalizedEmail);
        }
    }

    /**
     * An account created by "Sign in with Google/GitHub": no password (one can be set later through
     * "forgot password"), email already verified by the provider.
     */
    @Transactional
    public User registerExternal(String email, String displayName, Instant verifiedAt) {
        String normalizedEmail = User.normalizeEmail(email);
        User user = new User(normalizedEmail, displayName);
        user.markEmailVerified(verifiedAt);
        try {
            return userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            throw new EmailAlreadyRegisteredException(normalizedEmail);
        }
    }

    @Transactional(readOnly = true)
    public Optional<User> findByEmail(String email) {
        return userRepository.findByEmail(User.normalizeEmail(email));
    }

    @Transactional(readOnly = true)
    public Optional<User> findById(UUID id) {
        return userRepository.findById(id);
    }

}
