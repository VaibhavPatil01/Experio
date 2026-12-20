package com.experio.core.profile;

import com.experio.core.common.text.TextLists;
import com.experio.core.common.text.Texts;
import com.experio.core.common.validation.HttpUrl;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Body of {@code PUT /users/me/profile}: a full replacement (PUT semantics), so a field that is left out
 * is cleared. The version travels in the {@code If-Match} header.
 * <p>
 * The compact constructor normalizes before validation runs: text is trimmed and {@code ""} becomes
 * {@code null}, string lists are trimmed and de-duplicated, missing lists become empty lists.
 */
public record ProfileRequest(
        @NotBlank @Size(max = 100) String displayName,
        @Size(max = 150) String headline,
        @Size(max = 2000) String about,
        @Size(max = 100) String location,
        @Pattern(regexp = "\\+?[0-9][0-9 -]{5,17}[0-9]", message = "must be a phone number") String phone,
        @Min(0) @Max(50) Integer experienceYears,
        @Min(0) @Max(11) Integer experienceMonths,
        @Size(max = 50) List<@Size(max = 50) String> skills,
        @Size(max = 10) List<@Size(max = 100) String> preferredRoles,
        @Size(max = 10) List<@Size(max = 100) String> preferredLocations,
        @Size(max = 10) List<@HttpUrl String> socialLinks,
        @Size(max = 10) List<@NotNull @Valid Education> education,
        @Size(max = 20) List<@NotNull @Valid WorkExperience> workExperience,
        @Size(max = 20) List<@NotNull @Valid Certification> certifications,
        @Size(max = 20) List<@NotNull @Valid Project> projects,
        @Size(max = 20) List<@NotNull @Valid Award> awards,
        @Size(max = 10) List<@NotNull @Valid LanguageSkill> languages,
        // Owner-only sections (never shown to others); null clears them, like every other field
        @Valid PersonalDetails personalDetails,
        @Valid JobSearchDetails jobSearch
) {

    public ProfileRequest {
        displayName = Texts.trimToNull(displayName);
        headline = Texts.trimToNull(headline);
        about = Texts.trimToNull(about);
        location = Texts.trimToNull(location);
        phone = Texts.trimToNull(phone);
        skills = TextLists.clean(skills);
        preferredRoles = TextLists.clean(preferredRoles);
        preferredLocations = TextLists.clean(preferredLocations);
        socialLinks = TextLists.clean(socialLinks);
        education = orEmpty(education);
        workExperience = orEmpty(workExperience);
        certifications = orEmpty(certifications);
        projects = orEmpty(projects);
        awards = orEmpty(awards);
        languages = orEmpty(languages);
    }

    /** The form has two dropdowns (years, months); the database stores one number. */
    int totalExperienceMonths() {
        int years = experienceYears == null ? 0 : experienceYears;
        int months = experienceMonths == null ? 0 : experienceMonths;
        return years * 12 + months;
    }

    private static <T> List<T> orEmpty(List<T> values) {
        return values == null ? List.of() : values;
    }
}
