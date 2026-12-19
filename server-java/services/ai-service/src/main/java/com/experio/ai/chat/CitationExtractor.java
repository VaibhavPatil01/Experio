package com.experio.ai.chat;

import com.experio.ai.search.RetrievedPost;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the "[Source n]" markers in an answer and maps them back to the posts that were in the prompt.
 * <p>
 * Anti-hallucination guard: a number the model made up ("[Source 7]" when only 3 sources were given)
 * is dropped. A citation in the response therefore always points to a post that really was retrieved
 * for this question, never to something invented.
 */
final class CitationExtractor {

    /** "[Source 2]", "[source 2]", "[Sources 1, 3]", "[Source 1, Source 3]", "[Source 1 and 2]" */
    private static final Pattern MARKER = Pattern.compile("\\[\\s*sources?\\s*([^\\]]{1,40})]", Pattern.CASE_INSENSITIVE);
    private static final Pattern NUMBER = Pattern.compile("\\d{1,3}");

    private CitationExtractor() {
    }

    /** In order of first appearance in the answer, each post once. */
    static List<Citation> extract(String answer, List<RetrievedPost> sources) {
        Set<Integer> numbers = new LinkedHashSet<>();
        Matcher marker = MARKER.matcher(answer);
        while (marker.find()) {
            Matcher number = NUMBER.matcher(marker.group(1));
            while (number.find()) {
                int n = Integer.parseInt(number.group());
                if (n >= 1 && n <= sources.size()) {
                    numbers.add(n);
                }
            }
        }
        List<Citation> citations = new ArrayList<>();
        for (int n : numbers) {
            RetrievedPost post = sources.get(n - 1);
            citations.add(new Citation(n, post.postId(), post.title(), post.company(), post.role(), post.similarity()));
        }
        return citations;
    }
}
