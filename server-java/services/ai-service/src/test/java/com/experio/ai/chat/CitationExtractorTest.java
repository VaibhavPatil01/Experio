package com.experio.ai.chat;

import com.experio.ai.search.RetrievedPost;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class CitationExtractorTest {

    private final List<RetrievedPost> sources = List.of(post("Amazon SDE-1"), post("Google L3"), post("Flipkart SDE-2"));

    @Test
    void mapsMarkersToTheRetrievedPosts_inOrderOfFirstAppearance_eachOnce() {
        String answer = "Practise graphs [Source 3]. Revise OS [Source 1]. Graphs again [Source 3].";

        List<Citation> citations = CitationExtractor.extract(answer, sources);

        assertThat(citations).extracting(Citation::number).containsExactly(3, 1);
        assertThat(citations.getFirst().postId()).isEqualTo(sources.get(2).postId());
        assertThat(citations.getFirst().title()).isEqualTo("Flipkart SDE-2");
    }

    @Test
    void understandsTheUsualVariantsModelsWrite() {
        String answer = "a [source 1] b [Sources 2, 3] c [Source 1, Source 2] d [ Source 3 ]";

        assertThat(CitationExtractor.extract(answer, sources)).extracting(Citation::number).containsExactly(1, 2, 3);
    }

    @Test
    void dropsInventedNumbers() {
        String answer = "Made up [Source 7], zero [Source 0], real [Source 2].";

        assertThat(CitationExtractor.extract(answer, sources)).extracting(Citation::number).containsExactly(2);
    }

    @Test
    void citesNothing_whenThereAreNoMarkersOrNoSources() {
        assertThat(CitationExtractor.extract("Plain answer [1] (Source 2).", sources)).isEmpty();
        assertThat(CitationExtractor.extract("Answer [Source 1].", List.of())).isEmpty();
    }

    private static RetrievedPost post(String title) {
        return new RetrievedPost(UUID.randomUUID(), title, "Company", "SDE", 0.8, "Title: " + title);
    }
}
