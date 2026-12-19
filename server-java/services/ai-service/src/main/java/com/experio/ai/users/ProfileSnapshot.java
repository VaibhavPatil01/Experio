package com.experio.ai.users;

import java.util.List;
import java.util.Objects;

/**
 * This service's own copy of the profile carried by core-service's "profile.updated.v1" event
 * (tolerant reader: unknown fields are ignored, missing lists become empty).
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

    public ProfileSnapshot {
        skills = listOrEmpty(skills);
        preferredRoles = listOrEmpty(preferredRoles);
        workExperience = listOrEmpty(workExperience);
        education = listOrEmpty(education);
        projects = listOrEmpty(projects);
        certifications = listOrEmpty(certifications);
    }

    public record Work(String title, String company, String description) {
    }

    public record Study(String degree, String fieldOfStudy) {
    }

    public record Item(String title, String description) {
    }

    private static <T> List<T> listOrEmpty(List<T> list) {
        return list == null ? List.of() : list.stream().filter(Objects::nonNull).toList();
    }
}
