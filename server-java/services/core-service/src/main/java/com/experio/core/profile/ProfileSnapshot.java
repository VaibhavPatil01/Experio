package com.experio.core.profile;

import java.util.List;

/**
 * The part of a profile that says what a user is interested in, carried inside
 * {@link ProfileUpdatedEvent}. ai-service turns it into the user's embedding for recommendations.
 * <p>
 * Data minimization: only what matching needs. Contact details (phone, links), location, grades,
 * dates, awards and languages never leave core-service.
 */
public record ProfileSnapshot(
        String headline,
        String about,
        int experienceMonths,
        List<String> skills,
        List<String> preferredRoles,
        List<Work> workExperience,
        List<Study> education,
        List<Item> projects,
        List<String> certifications
) {

    public record Work(String title, String company, String description) {
    }

    public record Study(String degree, String fieldOfStudy) {
    }

    public record Item(String title, String description) {
    }

    static ProfileSnapshot of(UserProfile profile) {
        return new ProfileSnapshot(
                profile.getHeadline(),
                profile.getAbout(),
                profile.getExperienceMonths(),
                List.copyOf(profile.getSkills()),
                List.copyOf(profile.getPreferredRoles()),
                profile.getWorkExperience().stream()
                        .map(work -> new Work(work.title(), work.company(), work.description()))
                        .toList(),
                profile.getEducation().stream()
                        .map(study -> new Study(study.degree(), study.fieldOfStudy()))
                        .toList(),
                profile.getProjects().stream()
                        .map(project -> new Item(project.title(), project.description()))
                        .toList(),
                profile.getCertifications().stream().map(Certification::name).toList());
    }
}
