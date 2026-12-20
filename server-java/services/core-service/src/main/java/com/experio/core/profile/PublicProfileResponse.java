package com.experio.core.profile;

import com.experio.core.user.User;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * What anyone (even logged out) sees. A separate type instead of "the owner DTO with some fields nulled":
 * a private field can only leak if someone adds it here on purpose, never by forgetting to null it.
 */
public record PublicProfileResponse(
        UUID userId,
        String displayName,
        String avatarUrl,
        Instant memberSince,
        String headline,
        String about,
        String location,
        int experienceYears,
        int experienceMonths,
        List<String> skills,
        List<String> socialLinks,
        List<Education> education,
        List<WorkExperience> workExperience,
        List<Certification> certifications,
        List<Project> projects,
        List<Award> awards,
        List<LanguageSkill> languages,
        ProfileStats stats
) {

    static PublicProfileResponse from(UserProfile profile, ProfileStats stats) {
        User user = profile.getUser();
        return new PublicProfileResponse(
                profile.getUserId(),
                user.getDisplayName(),
                user.getAvatarUrl(),
                user.getCreatedAt(),
                profile.getHeadline(),
                profile.getAbout(),
                profile.getLocation(),
                profile.getExperienceMonths() / 12,
                profile.getExperienceMonths() % 12,
                profile.getSkills(),
                profile.getSocialLinks(),
                profile.getEducation(),
                profile.getWorkExperience(),
                profile.getCertifications(),
                profile.getProjects(),
                profile.getAwards(),
                profile.getLanguages(),
                stats);
    }
}
