package com.experio.ai.quota;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Map;

/**
 * @param dailyLimits uses per user and UTC day, by {@link AiFeature#key()}
 */
@ConfigurationProperties("experio.ai.quota")
public record QuotaProperties(Map<String, Integer> dailyLimits) {

    public QuotaProperties {
        dailyLimits = dailyLimits == null ? Map.of() : Map.copyOf(dailyLimits);
    }

    int dailyLimit(AiFeature feature) {
        Integer limit = dailyLimits.get(feature.key());
        if (limit == null || limit < 0) {
            // A forgotten limit must not silently mean "unlimited" (or "nothing"): fail loudly
            throw new IllegalStateException("Missing experio.ai.quota.daily-limits." + feature.key());
        }
        return limit;
    }
}
