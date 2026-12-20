package com.experio.core.profile;

import com.experio.core.user.User;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The owner's view of their profile: everything, including private fields (email, phone, job preferences). */
public record MyProfileResponse(
        UUID userId,
        String email,
        String displayName,
        String avatarUrl,
        String headline,
        String about,
        String location,
        String phone,
        int experienceYears,
        int experienceMonths,
        List<String> skills,
        List<String> preferredRoles,
        List<String> preferredLocations,
        List<String> socialLinks,
        List<Education> education,
        List<WorkExperience> workExperience,
        List<Certification> certifications,
        List<Project> projects,
        List<Award> awards,
        List<LanguageSkill> languages,
        PersonalDetails personalDetails,
        JobSearchDetails jobSearch,
        ResumeFile resume,
        Instant updatedAt,
        long version
) {

    static MyProfileResponse from(UserProfile profile) {
        User user = profile.getUser();
        return new MyProfileResponse(
                profile.getUserId(),
                user.getEmail(),
                user.getDisplayName(),
                user.getAvatarUrl(),
                profile.getHeadline(),
                profile.getAbout(),
                profile.getLocation(),
                profile.getPhone(),
                profile.getExperienceMonths() / 12,
                profile.getExperienceMonths() % 12,
                profile.getSkills(),
                profile.getPreferredRoles(),
                profile.getPreferredLocations(),
                profile.getSocialLinks(),
                profile.getEducation(),
                profile.getWorkExperience(),
                profile.getCertifications(),
                profile.getProjects(),
                profile.getAwards(),
                profile.getLanguages(),
                profile.getPersonalDetails(),
                profile.getJobSearch(),
                ResumeFile.of(profile),
                profile.getUpdatedAt(),
                profile.getVersion());
    }
}
