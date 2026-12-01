package com.focusflow.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

class AiCapabilitiesConfigurationTest {

	private static final String API_KEY = "focusflow.openai.api-key";

	private final ApplicationContextRunner contextRunner =
			new ApplicationContextRunner()
					.withUserConfiguration(PropertiesConfiguration.class)
					.withBean(ObjectMapper.class, ObjectMapper::new)
					.withBean(MeterRegistry.class, SimpleMeterRegistry::new)
					.withInitializer(context -> {
						var sources = context.getEnvironment().getPropertySources();
						sources.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
						sources.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
					});

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = " \t ")
	void missingOrBlankKeyDoesNotCreateProviderBeans(String key) {
		withKey(key).withUserConfiguration(OpenAiClientConfiguration.class).run(context -> {
			assertThat(context).hasSingleBean(OpenAiProperties.class);
			assertThat(context).doesNotHaveBean(CompletionClient.class);
			assertThat(context).doesNotHaveBean("openAiRestClient");
			assertThat(context).doesNotHaveBean("sleeper");
		});
	}

	@Test
	void nonblankKeyCreatesRealProviderBeans() {
		withKey("test-key").withUserConfiguration(OpenAiClientConfiguration.class).run(context -> {
			assertThat(context).hasSingleBean(CompletionClient.class);
			assertThat(context).hasSingleBean(OpenAiCompletionClient.class);
			assertThat(context).hasBean("openAiRestClient");
			assertThat(context).hasBean("sleeper");
		});
	}

	@ParameterizedTest
	@MethodSource("availabilityCases")
	void reportsAvailabilityFromKeyEvenWithoutAClient(String key, boolean enabled) {
		withKey(key).withUserConfiguration(AiAssistAvailability.class).run(context -> {
			assertThat(context).hasSingleBean(AiAssistAvailability.class);
			assertThat(context.getBean(AiAssistAvailability.class).enabled()).isEqualTo(enabled);
		});
	}

	private static Stream<Arguments> availabilityCases() {
		return Stream.of(
				Arguments.of(null, false),
				Arguments.of("", false),
				Arguments.of(" \t ", false),
				Arguments.of("test-key", true));
	}

	private ApplicationContextRunner withKey(String key) {
		return key == null ? contextRunner : contextRunner.withInitializer(context ->
				context.getEnvironment().getPropertySources().addFirst(
						new MapPropertySource("explicitAiKey", Map.of(API_KEY, key))));
	}

	@TestConfiguration(proxyBeanMethods = false)
	@EnableConfigurationProperties(OpenAiProperties.class)
	static class PropertiesConfiguration {}
}
