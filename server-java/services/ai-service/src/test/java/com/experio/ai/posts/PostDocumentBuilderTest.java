package com.experio.ai.posts;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PostDocumentBuilderTest {

    @Test
    void buildsALabelledSummary_inTheNodeFormat_withReadableEnumValues() {
        String document = PostDocumentBuilder.build(post("Two rounds, mostly Kafka.", List.of(
                new PostSnapshot.Round("ONLINE_ASSESSMENT", null, List.of("Arrays"), List.of(), null),
                new PostSnapshot.Round("TECHNICAL_INTERVIEW", "HARD", List.of("Kafka", "SQL"),
                        List.of("Design a rate limiter", "Explain ISR"), "  Think aloud  "))));

        assertThat(document).isEqualTo("""
                Entity Type: Interview Experience
                Title: Initech backend interview
                Company: Initech
                Role: SDE 1
                Result: Selected
                Hiring Type: On Campus
                Technologies: Java, Kafka
                Rounds Overview:
                - Round 1 (Online Assessment): Topics Covered: Arrays.
                - Round 2 (Technical Interview): Topics Covered: Kafka, SQL. Questions: Design a rate limiter; Explain ISR. Details: Think aloud
                Preparation Tips & Advice: Know your projects
                Experience: Two rounds, mostly Kafka.""");
    }

    @Test
    void leavesOutEmptyFields_insteadOfWritingEmptyLabels() {
        PostSnapshot discussion = new PostSnapshot(UUID.randomUUID(), null, false, "Initech", null, "DISCUSSION",
                "Is Initech hiring?", null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, Instant.now(), 0);

        assertThat(PostDocumentBuilder.build(discussion)).isEqualTo("""
                Entity Type: Discussion
                Title: Is Initech hiring?
                Company: Initech""");
    }

    @Test
    void cutsVeryLongPosts_keepingTheStructuredFieldsAtTheStart() {
        String document = PostDocumentBuilder.build(post("x".repeat(20_000), List.of()));

        assertThat(document).hasSize(PostDocumentBuilder.MAX_CHARS).startsWith("Entity Type: Interview Experience");
    }

    @Test
    void neverCutsASurrogatePairInHalf() {
        String prefix = PostDocumentBuilder.build(post("", List.of())) + "\nExperience: ";
        // Place an emoji (two chars) exactly across the cut
        String body = "a".repeat(PostDocumentBuilder.MAX_CHARS - prefix.length() - 1) + "😀" + "tail";

        String document = PostDocumentBuilder.build(post(body, List.of()));

        assertThat(document).hasSize(PostDocumentBuilder.MAX_CHARS - 1);
        assertThat(Character.isHighSurrogate(document.charAt(document.length() - 1))).isFalse();
    }

    private static PostSnapshot post(String contentText, List<PostSnapshot.Round> rounds) {
        return new PostSnapshot(UUID.randomUUID(), UUID.randomUUID(), false, "Initech", "SDE 1",
                "INTERVIEW_EXPERIENCE", "Initech backend interview", contentText, null, "ON_CAMPUS", null,
                "SELECTED", null, List.of("Java", "Kafka"), List.of(), null, null,
                null, null, "Know your projects", rounds, Instant.now(), 0);
    }
}
