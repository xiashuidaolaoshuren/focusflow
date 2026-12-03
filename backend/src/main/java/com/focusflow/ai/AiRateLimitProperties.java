package com.focusflow.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "focusflow.ai.rate-limit")
public record AiRateLimitProperties(Integer perHour) {

	public AiRateLimitProperties {
		if (perHour == null) {
			perHour = 30;
		} else if (perHour <= 0) {
			throw new IllegalArgumentException(
					"focusflow.ai.rate-limit.per-hour must be positive, got " + perHour);
		}
	}
}
