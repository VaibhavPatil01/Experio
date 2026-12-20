package com.experio.core.common.html;

import org.jsoup.Jsoup;
import org.jsoup.safety.Safelist;

/**
 * Cleans user-submitted rich-text HTML before it is stored (stored-XSS protection).
 * <p>
 * Uses an allow-list: only formatting tags survive; scripts, event handlers ({@code onerror=}),
 * {@code javascript:} URLs, styles and images are removed. The frontend is never trusted to do this,
 * because anyone can call the API directly.
 */
public final class HtmlSanitizer {

    private static final Safelist SAFELIST = Safelist.relaxed()
            .removeTags("img")
            .addProtocols("a", "href", "http", "https", "mailto")
            .addEnforcedAttribute("a", "rel", "nofollow noopener noreferrer");

    private HtmlSanitizer() {
    }

    public static SanitizedHtml sanitize(String html) {
        if (html == null || html.isBlank()) {
            return new SanitizedHtml(null, null);
        }
        String cleanHtml = Jsoup.clean(html, SAFELIST);
        String plainText = Jsoup.parse(cleanHtml).text();
        return new SanitizedHtml(cleanHtml, plainText);
    }

    /**
     * @param html safe HTML to store and render
     * @param text plain text for full-text search and summaries
     */
    public record SanitizedHtml(String html, String text) {
    }
}
