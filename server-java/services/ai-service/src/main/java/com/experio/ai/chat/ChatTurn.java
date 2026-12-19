package com.experio.ai.chat;

import com.experio.ai.quota.QuotaReservation;

/**
 * A question that has been accepted (owned session, quota taken, question saved) and now needs its answer.
 *
 * @param session  as it was when the question arrived (summary and boundary included)
 * @param question the saved question, with its seq
 */
record ChatTurn(ChatSession session, ChatMessage question, QuotaReservation reservation) {
}
