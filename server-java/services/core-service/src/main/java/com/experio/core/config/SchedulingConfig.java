package com.experio.core.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Turns {@code @Scheduled} methods on. Tests set {@code experio.scheduling.enabled=false} so background
 * jobs cannot race with assertions; they call the job logic directly instead.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnBooleanProperty(name = "experio.scheduling.enabled", matchIfMissing = true)
@EnableScheduling
public class SchedulingConfig {
}
