package com.experio.core.profile;

import com.experio.core.user.User;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * The public-facing "about me" of a user, kept apart from {@link User} (identity and credentials).
 * <p>
 * {@code @MapsId}: the profile has no id of its own; its primary key IS the user's id (shared primary key).
 * That makes the 1:1 relation impossible to break (a second profile for the same user would be a
 * duplicate primary key) and saves an extra unique index on a {@code user_id} column.
 */
@Entity
@Table(name = "user_profiles")
public class UserProfile {

    @Id
    private UUID userId;

    @MapsId
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id")
    private User user;

    private String headline;

    /** Plain text; the frontend escapes it when rendering. */
    private String about;

    private String location;

    /** Private: only ever returned to the owner. */
    private String phone;

    private short experienceMonths;

    @JdbcTypeCode(SqlTypes.ARRAY)
    private List<String> skills = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.ARRAY)
    private List<String> preferredRoles = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.ARRAY)
    private List<String> preferredLocations = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.ARRAY)
    private List<String> socialLinks = new ArrayList<>();

    // JSONB columns: Hibernate (de)serializes the whole list with Jackson on every read/write
    @JdbcTypeCode(SqlTypes.JSON)
    private List<Education> education = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    private List<WorkExperience> workExperience = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    private List<Certification> certifications = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    private List<Project> projects = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    private List<Award> awards = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    private List<LanguageSkill> languages = new ArrayList<>();

    /** Private: only ever returned to the owner. */
    @JdbcTypeCode(SqlTypes.JSON)
    private PersonalDetails personalDetails;

    /** Private: only ever returned to the owner. */
    @JdbcTypeCode(SqlTypes.JSON)
    private JobSearchDetails jobSearch;

    /** Private: the file may hold the phone number and address. */
    private String resumeUrl;

    private String resumeFileName;

    @CreationTimestamp
    private Instant createdAt;

    /**
     * Set explicitly on every accepted write (no {@code @UpdateTimestamp}). That makes every successful
     * PUT dirty, so {@link #version} always moves on, even when only the display name (stored in
     * {@code users}) changed. The ETag is this version, so it must change whenever the representation does.
     */
    private Instant updatedAt;

    @Version
    private Long version;

    protected UserProfile() {
        // Required by JPA
    }

    /** An empty profile for a freshly registered user. */
    public UserProfile(User user, Instant now) {
        this.user = user;
        this.updatedAt = now;
    }

    /** Full replacement with already validated and normalized input. */
    void replaceWith(ProfileRequest request, Instant now) {
        this.headline = request.headline();
        this.about = request.about();
        this.location = request.location();
        this.phone = request.phone();
        this.experienceMonths = (short) request.totalExperienceMonths();
        this.skills = new ArrayList<>(request.skills());
        this.preferredRoles = new ArrayList<>(request.preferredRoles());
        this.preferredLocations = new ArrayList<>(request.preferredLocations());
        this.socialLinks = new ArrayList<>(request.socialLinks());
        this.education = new ArrayList<>(request.education());
        this.workExperience = new ArrayList<>(request.workExperience());
        this.certifications = new ArrayList<>(request.certifications());
        this.projects = new ArrayList<>(request.projects());
        this.awards = new ArrayList<>(request.awards());
        this.languages = new ArrayList<>(request.languages());
        this.personalDetails = request.personalDetails();
        this.jobSearch = request.jobSearch();
        this.updatedAt = now;
    }

    /** Set by the upload endpoint, not by the profile form. */
    void attachResume(String url, String fileName, Instant now) {
        this.resumeUrl = url;
        this.resumeFileName = fileName;
        this.updatedAt = now;
    }

    void removeResume(Instant now) {
        attachResume(null, null, now);
    }

    public PersonalDetails getPersonalDetails() {
        return personalDetails;
    }

    public JobSearchDetails getJobSearch() {
        return jobSearch;
    }

    public String getResumeUrl() {
        return resumeUrl;
    }

    public String getResumeFileName() {
        return resumeFileName;
    }

    public UUID getUserId() {
        return userId;
    }

    public User getUser() {
        return user;
    }

    public String getHeadline() {
        return headline;
    }

    public String getAbout() {
        return about;
    }

    public String getLocation() {
        return location;
    }

    public String getPhone() {
        return phone;
    }

    public int getExperienceMonths() {
        return experienceMonths;
    }

    public List<String> getSkills() {
        return Collections.unmodifiableList(skills);
    }

    public List<String> getPreferredRoles() {
        return Collections.unmodifiableList(preferredRoles);
    }

    public List<String> getPreferredLocations() {
        return Collections.unmodifiableList(preferredLocations);
    }

    public List<String> getSocialLinks() {
        return Collections.unmodifiableList(socialLinks);
    }

    public List<Education> getEducation() {
        return Collections.unmodifiableList(education);
    }

    public List<WorkExperience> getWorkExperience() {
        return Collections.unmodifiableList(workExperience);
    }

    public List<Certification> getCertifications() {
        return Collections.unmodifiableList(certifications);
    }

    public List<Project> getProjects() {
        return Collections.unmodifiableList(projects);
    }

    public List<Award> getAwards() {
        return Collections.unmodifiableList(awards);
    }

    public List<LanguageSkill> getLanguages() {
        return Collections.unmodifiableList(languages);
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
        if (!(o instanceof UserProfile other)) return false;
        return userId != null && userId.equals(other.getUserId());
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
