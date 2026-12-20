package com.experio.core.profile;

/** The resume attached to the profile (owner-only), or null when none is. */
public record ResumeFile(String url, String fileName) {

    static ResumeFile of(UserProfile profile) {
        return profile.getResumeUrl() == null ? null : new ResumeFile(profile.getResumeUrl(), profile.getResumeFileName());
    }
}
