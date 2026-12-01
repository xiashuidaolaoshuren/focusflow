package com.focusflow.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class AiRateLimitConfigurationTest {

	private final ApplicationContextRunner contextRunner =
			new ApplicationContextRunner().withUserConfiguration(AiRateLimitConfiguration.class);

	@Test
	void bindsDefaultCapacityOfThirtyWithoutAnAiKey() {
		contextRunner.run(context -> {
			assertThat(context).hasSingleBean(AiRateLimiter.class);
			AiRateLimiter limiter = context.getBean(AiRateLimiter.class);
			for (int i = 0; i < 30; i++) {
				limiter.reserve(7L).commit();
			}
			assertThatThrownBy(() -> limiter.reserve(7L))
					.isInstanceOf(AiRateLimitedException.class);
		});
	}

	@Test
	void honorsCustomCapacity() {
		contextRunner
				.withPropertyValues("focusflow.ai.rate-limit.per-hour=2")
				.run(context -> {
					AiRateLimiter limiter = context.getBean(AiRateLimiter.class);
					limiter.reserve(7L).commit();
					limiter.reserve(7L).commit();
					assertThatThrownBy(() -> limiter.reserve(7L))
							.isInstanceOf(AiRateLimitedException.class);
				});
	}

	@Test
	void rejectsNonpositiveCapacity() {
		contextRunner
				.withPropertyValues("focusflow.ai.rate-limit.per-hour=0")
				.run(context -> assertThat(context).hasFailed());

		contextRunner
				.withPropertyValues("focusflow.ai.rate-limit.per-hour=-3")
				.run(context -> assertThat(context).hasFailed());
	}
}
