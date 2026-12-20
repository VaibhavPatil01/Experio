package com.experio.core.user;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.annotations.UuidGenerator;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Entity
@Table(name = "users")
public class User {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private String email;

    private String passwordHash;

    private String displayName;

    /** Public URL of the profile picture (on the media storage), or null. Shown wherever the name is. */
    private String avatarUrl;

    @Enumerated(EnumType.STRING)
    private Role role = Role.USER;

    private Instant emailVerifiedAt;

    @CreationTimestamp
    private Instant createdAt;

    @UpdateTimestamp
    private Instant updatedAt;

    @Version
    private Long version;

    protected User() {
        // Required by JPA. Not for application code.
    }

    public User(String email, String displayName) {
        this.email = normalizeEmail(email);
        this.displayName = displayName;
    }

    public static User withPassword(String email, String displayName, String passwordHash) {
        User user = new User(email, displayName);
        user.passwordHash = passwordHash;
        return user;
    }

    public boolean isEmailVerified() {
        return emailVerifiedAt != null;
    }

    public void markEmailVerified(Instant verifiedAt) {
        if (emailVerifiedAt == null) {
            emailVerifiedAt = verifiedAt;
        }
    }

    /** @param passwordHash already encoded (BCrypt), never the raw password */
    public void changePassword(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    /**
     * Drops a password nobody proved to own. Used when an unverified account is claimed by the real
     * owner of the email through Google/GitHub: whoever typed that password (possibly someone who
     * registered the address first, to wait for the owner) must not keep a way in.
     */
    public void removePassword() {
        this.passwordHash = null;
    }

    /** @param avatarUrl null removes the picture */
    public void changeAvatar(String avatarUrl) {
        this.avatarUrl = avatarUrl;
    }

    public String getAvatarUrl() {
        return avatarUrl;
    }

    /** @param displayName already validated: trimmed, not blank, at most 100 characters */
    public void rename(String displayName) {
        this.displayName = displayName;
    }

    static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    public UUID getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public String getDisplayName() {
        return displayName;
    }

    public Role getRole() {
        return role;
    }

    public Instant getEmailVerifiedAt() {
        return emailVerifiedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Long getVersion() {
        return version;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof User other)) return false;
        return id != null && id.equals(other.getId());
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
