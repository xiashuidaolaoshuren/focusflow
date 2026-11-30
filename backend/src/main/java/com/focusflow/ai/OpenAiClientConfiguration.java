package com.focusflow.ai;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
public class OpenAiClientConfiguration {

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
