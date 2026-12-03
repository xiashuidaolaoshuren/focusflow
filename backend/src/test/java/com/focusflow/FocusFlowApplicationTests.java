package com.focusflow;

import static org.assertj.core.api.Assertions.assertThat;

import com.focusflow.ai.AiAssistAvailability;
import com.focusflow.ai.CompletionClient;
import com.focusflow.testsupport.PostgresTestcontainerConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = "focusflow.openai.api-key=")
@ActiveProfiles("test")
@Import(PostgresTestcontainerConfig.class)
class FocusFlowApplicationTests {

	@Autowired private ApplicationContext context;

	@Test
	void contextLoadsWithoutAnAiKey() {
		assertThat(context.getBean(AiAssistAvailability.class).enabled()).isFalse();
		assertThat(context.getBeansOfType(CompletionClient.class)).isEmpty();
	}
}
