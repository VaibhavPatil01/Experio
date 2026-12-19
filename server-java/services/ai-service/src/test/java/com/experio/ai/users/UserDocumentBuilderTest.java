package com.experio.ai.users;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class UserDocumentBuilderTest {

    @Test
    void buildsALabelledSummaryOfTheUsersInterests() {
        ProfileSnapshot profile = new ProfileSnapshot("SDE-1 @ Acme", "I like distributed systems.", 18,
                List.of("Java", "Kafka"), List.of("Backend Engineer"),
                List.of(new ProfileSnapshot.Work("SDE-1", "Acme", "Payments team")),
                List.of(new ProfileSnapshot.Study("B.E.", "Computer"), new ProfileSnapshot.Study("M.Tech", null)),
                List.of(new ProfileSnapshot.Item("Experio", null)),
                List.of("AWS CCP"));

        assertThat(UserDocumentBuilder.build(profile)).hasValue("""
                Entity Type: User Profile
                Headline: SDE-1 @ Acme
                About: I like distributed systems.
                Skills: Java, Kafka
                Preferred Roles: Backend Engineer
                Experience: 1 year 6 months
                Work Experience:
                - SDE-1 at Acme: Payments team
                Education:
                - B.E. in Computer
                - M.Tech
                Projects:
                - Experio
                Certifications: AWS CCP""");
    }

    @Test
    void aProfileWithoutInterests_isNotEmbeddedAtAll() {
        // Education alone (or nothing) says too little to recommend from
        ProfileSnapshot profile = new ProfileSnapshot("  ", null, 24, null, null, null,
                List.of(new ProfileSnapshot.Study("B.E.", "Computer")), null, null);

        assertThat(UserDocumentBuilder.build(profile)).isEmpty();
    }
}
