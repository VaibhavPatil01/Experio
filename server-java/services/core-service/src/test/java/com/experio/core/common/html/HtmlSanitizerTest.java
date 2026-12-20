package com.experio.core.common.html;

import com.experio.core.common.html.HtmlSanitizer.SanitizedHtml;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class HtmlSanitizerTest {

    @Test
    void keepsFormattingTags() {
        SanitizedHtml result = HtmlSanitizer.sanitize(
                "<h2>Round 1</h2><p>Asked <strong>two</strong> <em>graph</em> questions</p><ul><li>BFS</li></ul><pre><code>int x;</code></pre>");

        assertThat(result.html())
                .contains("<h2>Round 1</h2>", "<strong>two</strong>", "<em>graph</em>", "<li>BFS</li>", "<code>int x;</code>");
    }

    @Test
    void removesScriptTags() {
        SanitizedHtml result = HtmlSanitizer.sanitize("<p>Hello</p><script>alert('xss')</script>");

        assertThat(result.html()).doesNotContain("script", "alert").contains("<p>Hello</p>");
    }

    @Test
    void removesEventHandlersAndImages() {
        SanitizedHtml result = HtmlSanitizer.sanitize("<img src=x onerror=\"alert(1)\"><p onclick=\"steal()\">Hi</p>");

        assertThat(result.html()).doesNotContain("onerror", "onclick", "<img", "alert", "steal").contains("<p>Hi</p>");
    }

    @Test
    void removesJavascriptUrls_andHardensLinks() {
        SanitizedHtml dangerous = HtmlSanitizer.sanitize("<a href=\"javascript:alert(1)\">click</a>");
        SanitizedHtml normal = HtmlSanitizer.sanitize("<a href=\"https://leetcode.com\">LeetCode</a>");

        assertThat(dangerous.html()).doesNotContain("javascript");
        assertThat(normal.html())
                .contains("href=\"https://leetcode.com\"")
                .contains("rel=\"nofollow noopener noreferrer\"");
    }

    @Test
    void extractsPlainTextForSearch() {
        SanitizedHtml result = HtmlSanitizer.sanitize("<h2>Amazon SDE</h2><p>Three <b>DSA</b> rounds</p>");

        assertThat(result.text()).isEqualTo("Amazon SDE Three DSA rounds");
    }

    @Test
    void blankInput_returnsNulls() {
        assertThat(HtmlSanitizer.sanitize("   ")).isEqualTo(new SanitizedHtml(null, null));
        assertThat(HtmlSanitizer.sanitize(null)).isEqualTo(new SanitizedHtml(null, null));
    }
}
