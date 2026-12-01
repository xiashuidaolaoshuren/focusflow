package com.focusflow.testsupport;

import static org.mockito.Mockito.mock;

import com.focusflow.ai.CompletionClient;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Opt-in provider stub; tests enable assist with an explicit nonblank API-key property. */
@TestConfiguration(proxyBeanMethods = false)
public class AiAssistTestConfiguration {

	@Bean
	@Primary
	CompletionClient stubCompletionClient() {
		return mock(CompletionClient.class);
	}
}
