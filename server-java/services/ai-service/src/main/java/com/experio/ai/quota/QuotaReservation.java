package com.experio.ai.quota;

/**
 * One use taken from a daily quota. Keeps the exact Redis key, so a refund after midnight still goes
 * back to the day it was taken from.
 *
 * @param remaining uses left today after this one
 */
public record QuotaReservation(String key, int remaining) {
}
