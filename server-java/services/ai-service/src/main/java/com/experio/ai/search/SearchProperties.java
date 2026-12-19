package com.experio.ai.search;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Tuned for gemini-embedding-001 (values carried over from the Node app).
 * <p>
 * Large embedding models suffer from the "narrow cone" effect: even unrelated texts in the same
 * language and format score around 0.55 - 0.60 cosine similarity, and the real differences live in a
 * narrow band above that. So a raw score of 0.68 is a good match, and showing "68%" would undersell it.
 *
 * @param searchMinSimilarity free-text search drops results below this: they are unrelated
 * @param matchFloor          similarity shown as a 0% match
 * @param matchCeiling        similarity shown as a 100% match (min-max normalization in between)
 * @param queryCacheSize      most recent distinct search queries whose embedding is kept in memory
 */
@Validated
@ConfigurationProperties(prefix = "experio.ai.search")
public record SearchProperties(
        @DecimalMin("0.0") @DecimalMax("1.0") float searchMinSimilarity,
        @DecimalMin("0.0") @DecimalMax("1.0") double matchFloor,
        @DecimalMin("0.0") @DecimalMax("1.0") double matchCeiling,
        @Min(0) int queryCacheSize
) {

    /** 0 - 100, for the "87% match" badge. */
    public int matchPercent(double similarity) {
        double normalized = (similarity - matchFloor) / (matchCeiling - matchFloor);
        return (int) Math.round(Math.max(0, Math.min(1, normalized)) * 100);
    }
}
