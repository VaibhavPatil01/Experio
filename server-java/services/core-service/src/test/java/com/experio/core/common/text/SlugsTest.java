package com.experio.core.common.text;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SlugsTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Google                       | google",
            "  Google   India             | google-india",
            "GOOGLE                       | google",
            "Société Générale             | societe-generale",
            "Tata Consultancy Services    | tata-consultancy-services",
            "C++ Labs                     | c-labs",
            "Amazon.com, Inc.             | amazon-com-inc",
            "100ms                        | 100ms"
    })
    void of_createsUrlFriendlySlug(String input, String expected) {
        assertThat(Slugs.of(input)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "!!!", "---"})
    void of_rejectsTextWithoutLettersOrDigits(String input) {
        assertThatThrownBy(() -> Slugs.of(input)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "  Google   India  | Google India",
            "Amazon            | Amazon"
    })
    void cleanDisplayName_trimsAndCollapsesWhitespace(String input, String expected) {
        assertThat(Slugs.cleanDisplayName(input)).isEqualTo(expected);
    }
}
