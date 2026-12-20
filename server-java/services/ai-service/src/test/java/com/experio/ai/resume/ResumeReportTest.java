package com.experio.ai.resume;

import com.experio.ai.resume.ResumeReport.Basis;
import com.experio.ai.resume.ResumeReport.Priority;
import com.experio.ai.resume.ResumeReport.Recommendation;
import com.experio.ai.resume.ResumeReport.Rewrite;
import com.experio.ai.resume.ResumeReport.Scores;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ResumeReportTest {

    private static final String RESUME = """
            Experience
            • Built a payments   service in Java
            – Reduced report time from 2 hours to 5 minutes""";

    @Test
    void scoresAreKeptBetweenZeroAndHundred() {
        ResumeReport clean = report(new Scores(150, -5, 100, 0, 42), List.of(), List.of()).sanitized(0, RESUME);

        assertThat(clean.scores()).isEqualTo(new Scores(100, 0, 100, 0, 42));
    }

    @Test
    void onlySourceNumbersThatWereGivenSurvive_andPlatformClaimsNeedOne() {
        ResumeReport clean = report(scores(), List.of(
                recommendation(Basis.PLATFORM, Arrays.asList(2, 0, 3, 2, null, 7)),
                recommendation(Basis.PLATFORM, List.of(9)),
                recommendation(null, null)), List.of()).sanitized(3, RESUME);

        assertThat(clean.recommendations()).extracting(Recommendation::sources)
                .containsExactly(List.of(2, 3), List.of(), List.of());
        // "Based on interview experiences" with no real experience behind it is general advice
        assertThat(clean.recommendations()).extracting(Recommendation::basis)
                .containsExactly(Basis.PLATFORM, Basis.GENERAL, Basis.GENERAL);
        assertThat(clean.citedSources()).containsExactly(2, 3);
    }

    @Test
    void rewritesMustQuoteTheResume_ignoringCaseSpacesAndBullets() {
        ResumeReport clean = report(scores(), List.of(), List.of(
                new Rewrite("built a payments service in java", "Built a Java payments service", "verb"),
                new Rewrite("- Reduced report time from 2 hours to 5 minutes", "Cut report time 24x", "metric"),
                new Rewrite("Led a team of 50 engineers", "Led 50 engineers", "invented"),
                new Rewrite(" • – ", "Something", "only bullets"),
                new Rewrite("Experience", null, "no improvement"))).sanitized(0, RESUME);

        assertThat(clean.rewrites()).extracting(Rewrite::reason).containsExactly("verb", "metric");
    }

    @Test
    void aReportWithoutSummaryOrScores_isInvalid() {
        assertThatThrownBy(() -> new ResumeReport(" ", scores(), null, null, null, null, null).sanitized(0, RESUME))
                .isInstanceOf(ResumeReport.InvalidReportException.class);
        assertThatThrownBy(() -> new ResumeReport("Fine", null, null, null, null, null, null).sanitized(0, RESUME))
                .isInstanceOf(ResumeReport.InvalidReportException.class);
    }

    @Test
    void missingListsBecomeEmpty_blankItemsAreDropped_andListsAreCapped() {
        List<String> strengths = new ArrayList<>(Collections.nCopies(15, "Clear structure"));
        strengths.addFirst("  ");
        strengths.add(1, null);

        ResumeReport clean = new ResumeReport(" Good. ", scores(), strengths, null, null, null, null).sanitized(0, RESUME);

        assertThat(clean.summary()).isEqualTo("Good.");
        assertThat(clean.strengths()).hasSize(ResumeReport.MAX_ITEMS).doesNotContain("  ");
        assertThat(clean.skillGaps()).isEmpty();
        assertThat(clean.recommendations()).isEmpty();
        assertThat(clean.rewrites()).isEmpty();
        assertThat(clean.atsIssues()).isEmpty();
    }

    private static ResumeReport report(Scores scores, List<Recommendation> recommendations, List<Rewrite> rewrites) {
        return new ResumeReport("Summary", scores, List.of(), List.of(), recommendations, rewrites, List.of());
    }

    private static Scores scores() {
        return new Scores(70, 70, 70, 70, 70);
    }

    private static Recommendation recommendation(Basis basis, List<Integer> sources) {
        return new Recommendation(Priority.HIGH, "Title", "Problem", "Suggestion", basis, sources);
    }
}
