package com.experio.ai.search;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SearchPropertiesTest {

    private final SearchProperties gemini = new SearchProperties(0.60f, 0.60, 0.75, 500);

    @Test
    void stretchesTheNarrowBandOfMeaningfulSimilarities_toZeroToHundredPercent() {
        assertThat(gemini.matchPercent(0.60)).isZero();
        assertThat(gemini.matchPercent(0.675)).isEqualTo(50);
        assertThat(gemini.matchPercent(0.75)).isEqualTo(100);
    }

    @Test
    void clampsOutsideTheBand() {
        assertThat(gemini.matchPercent(0.31)).isZero();
        assertThat(gemini.matchPercent(0.93)).isEqualTo(100);
    }
}
