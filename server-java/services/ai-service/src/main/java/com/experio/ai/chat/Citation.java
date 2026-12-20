package com.experio.ai.chat;

import java.util.UUID;

/**
 * A post that an answer cites as "[Source n]". Enough to render a link card; the frontend opens the
 * post from core-service. No author, as everywhere in ai-service.
 *
 * @param number     the n of "[Source n]" in the answer text
 * @param similarity how close the post was to the question (0 - 1)
 */
public record Citation(int number, UUID postId, String title, String company, String role, double similarity) {
}
