package com.springboot.api.expensetracker.alerts;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Turns on the daily reminder job. APP_ALERTS_ENABLED=false switches it off, for example on a second server. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.alerts.enabled", havingValue = "true", matchIfMissing = true)
class SchedulingConfig {
}
