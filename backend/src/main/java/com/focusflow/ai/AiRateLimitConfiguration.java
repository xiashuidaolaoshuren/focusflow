package com.focusflow.ai;

import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(AiRateLimitProperties.class)
public class AiRateLimitConfiguration {

	@Bean
	AiRateLimiter aiRateLimiter(AiRateLimitProperties properties) {
		return new AiRateLimiter(properties, Clock.systemUTC());
	}
}
