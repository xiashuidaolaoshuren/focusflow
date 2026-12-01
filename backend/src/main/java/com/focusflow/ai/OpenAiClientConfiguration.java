package com.focusflow.ai;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
@Conditional(OpenAiClientConfiguration.NonblankApiKeyCondition.class)
public class OpenAiClientConfiguration {

	static class NonblankApiKeyCondition implements Condition {

		@Override
		public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
			return OpenAiProperties.hasApiKey(
					context.getEnvironment().getProperty(OpenAiProperties.API_KEY_PROPERTY));
		}
	}

	@Bean
	Sleeper sleeper() {
		return duration -> Thread.sleep(duration.toMillis());
	}

	@Bean
	RestClient openAiRestClient(OpenAiProperties properties) {
		SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
		requestFactory.setConnectTimeout(properties.connectTimeout());
		requestFactory.setReadTimeout(properties.readTimeout());
		return RestClient.builder()
				.baseUrl(properties.baseUrl())
				.requestFactory(requestFactory)
				.build();
	}

	@Bean
	@ConditionalOnMissingBean(CompletionClient.class)
	OpenAiCompletionClient openAiCompletionClient(
			RestClient openAiRestClient,
			OpenAiProperties properties,
			com.fasterxml.jackson.databind.ObjectMapper objectMapper,
			Sleeper sleeper,
			MeterRegistry meterRegistry) {
		return new OpenAiCompletionClient(
				openAiRestClient, properties, objectMapper, sleeper, meterRegistry);
	}
}
