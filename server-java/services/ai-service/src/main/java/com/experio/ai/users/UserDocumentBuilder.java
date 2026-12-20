package com.experio.ai.users;

import com.experio.ai.text.EmbeddingText;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static com.experio.ai.text.EmbeddingText.add;
import static com.experio.ai.text.EmbeddingText.hasText;

/**
 * Turns a profile into the text that gets embedded, in the same labelled style as posts, so a profile
 * ("Skills: Java, Kafka") lands close to the posts that talk about the same things.
 */
final class UserDocumentBuilder {

    private UserDocumentBuilder() {
    }

    /**
     * @return empty when the profile says nothing about the user's interests. Embedding a near-empty
     *         text would give a vector that is "close" to random posts, i.e. confident-looking but
     *         meaningless recommendations; better to recommend nothing and ask for a profile.
     */
    static Optional<String> build(ProfileSnapshot profile) {
        if (!describesInterests(profile)) {
            return Optional.empty();
        }

        List<String> lines = new ArrayList<>();
        lines.add("Entity Type: User Profile");
        add(lines, "Headline", profile.headline());
        add(lines, "About", profile.about());
        add(lines, "Skills", profile.skills());
        add(lines, "Preferred Roles", profile.preferredRoles());
        add(lines, "Experience", experience(profile.experienceMonths()));

        if (!profile.workExperience().isEmpty()) {
            lines.add("Work Experience:");
            for (ProfileSnapshot.Work work : profile.workExperience()) {
                lines.add("- " + join(work.title() + " at " + work.company(), work.description()));
            }
        }
        if (!profile.education().isEmpty()) {
            lines.add("Education:");
            for (ProfileSnapshot.Study study : profile.education()) {
                lines.add("- " + (hasText(study.fieldOfStudy())
                        ? study.degree() + " in " + study.fieldOfStudy() : study.degree()));
            }
        }
        if (!profile.projects().isEmpty()) {
            lines.add("Projects:");
            for (ProfileSnapshot.Item project : profile.projects()) {
                lines.add("- " + join(project.title(), project.description()));
            }
        }
        add(lines, "Certifications", profile.certifications());
        return Optional.of(EmbeddingText.join(lines));
    }

    private static boolean describesInterests(ProfileSnapshot profile) {
        return hasText(profile.headline()) || hasText(profile.about())
                || !profile.skills().isEmpty() || !profile.preferredRoles().isEmpty()
                || !profile.workExperience().isEmpty() || !profile.projects().isEmpty();
    }

    private static String experience(int months) {
        if (months <= 0) {
            return null;
        }
        int years = months / 12;
        int rest = months % 12;
        String yearPart = years == 0 ? "" : years + (years == 1 ? " year" : " years");
        String monthPart = rest == 0 ? "" : rest + (rest == 1 ? " month" : " months");
        return (yearPart + " " + monthPart).strip();
    }

    private static String join(String title, String description) {
        return hasText(description) ? title + ": " + description.strip() : title;
    }
}
