package com.experio.ai.posts;

import com.experio.ai.text.EmbeddingText;

import java.util.ArrayList;
import java.util.List;

import static com.experio.ai.text.EmbeddingText.add;
import static com.experio.ai.text.EmbeddingText.hasText;
import static com.experio.ai.text.EmbeddingText.humanize;

/**
 * Turns a post into the text that gets embedded.
 * <p>
 * An embedding captures what a text is ABOUT, so the text is a labelled summary ("Company: ...",
 * "Technologies: ...") rather than raw HTML or JSON: labels give the model context, and noise
 * (markup, ids, salary figures) would only blur the vector. The format follows the Node version, so
 * search quality and the tuned similarity thresholds carry over.
 * <p>
 * Order matters: the most telling fields come first and the free-text body comes last, because the
 * embedding model only reads a limited number of tokens and cuts off the rest.
 */
final class PostDocumentBuilder {

    static final int MAX_CHARS = EmbeddingText.MAX_CHARS;

    private PostDocumentBuilder() {
    }

    static String build(PostSnapshot post) {
        List<String> lines = new ArrayList<>();
        lines.add("Entity Type: " + ("DISCUSSION".equals(post.postType()) ? "Discussion" : "Interview Experience"));
        add(lines, "Title", post.title());
        add(lines, "Company", post.company());
        add(lines, "Role", post.role());
        add(lines, "Result", humanize(post.interviewResult()));
        add(lines, "Domain", post.domain());
        add(lines, "Hiring Type", humanize(post.hiringType()));
        add(lines, "Interview Mode", humanize(post.interviewMode()));
        add(lines, "Difficulty", humanize(post.difficulty()));
        add(lines, "Technologies", post.technologies());
        add(lines, "DSA Topics", post.dsaTopics());
        add(lines, "Core Subjects", post.coreSubjects());

        if (!post.rounds().isEmpty()) {
            lines.add("Rounds Overview:");
            for (int i = 0; i < post.rounds().size(); i++) {
                lines.add(round(i + 1, post.rounds().get(i)));
            }
        }

        add(lines, "Preparation Duration", post.preparationDuration());
        add(lines, "Preparation Resources", post.preparationResources());
        add(lines, "Preparation Tips & Advice", post.overallTips());
        add(lines, "Experience", post.contentText());
        return EmbeddingText.join(lines);
    }

    private static String round(int number, PostSnapshot.Round round) {
        String type = round.roundType() == null ? "Technical" : humanize(round.roundType());
        StringBuilder line = new StringBuilder("- Round ").append(number).append(" (").append(type).append("):");
        if (!round.topicsCovered().isEmpty()) {
            line.append(" Topics Covered: ").append(String.join(", ", round.topicsCovered())).append('.');
        }
        if (!round.questionsAsked().isEmpty()) {
            line.append(" Questions: ").append(String.join("; ", round.questionsAsked())).append('.');
        }
        if (hasText(round.experienceAndTips())) {
            line.append(" Details: ").append(round.experienceAndTips().strip());
        }
        return line.toString();
    }
}
