package com.experio.ai.quota;

import java.time.Instant;

/** What the UI shows: "3 of 20 answers left today, resets at midnight UTC". */
public record QuotaStatus(int limit, int used, int remaining, Instant resetsAt) {
}
