package com.focusflow.ai.estimate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.focusflow.ai.CompletionClient;
import com.focusflow.ai.dto.EstimateSuggestionRequest;
import com.focusflow.ai.dto.EstimateSuggestionResponse;
import com.focusflow.testsupport.AiAssistTestConfiguration;
import com.focusflow.testsupport.PostgresTestcontainerConfig;
import com.focusflow.testsupport.UserTestBuilder;
import com.focusflow.user.UserRepository;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = "focusflow.openai.api-key=test-key")
@Import({PostgresTestcontainerConfig.class, AiAssistTestConfiguration.class})
@WithMockUser(username = "estimate-it-owner")
class EstimateSuggestionServiceIT {

	@Autowired EstimateSuggestionService estimateSuggestionService;

	@Autowired CompletionClient completionClient;

	@Autowired UserRepository userRepository;

	@Test
	void suggest_callsTheProviderWithoutAnOpenTransaction() {
		userRepository
				.findByUsername("estimate-it-owner")
				.orElseGet(
						() ->
								userRepository.save(
										UserTestBuilder.user()
												.withUsername("estimate-it-owner")
												.withEmail("estimate-it-owner@example.com")
												.withPasswordHash(
														"$2a$10$7777777777777777777777777777777777777777777777777777777")
												.build()));
		AtomicBoolean transactionWasActive = new AtomicBoolean(true);
		when(completionClient.complete(eq("estimate"), anyString()))
				.thenAnswer(
						invocation -> {
							transactionWasActive.set(
									TransactionSynchronizationManager
											.isActualTransactionActive());
							return "{\"minutes\": 90, \"reason\": \"ok\", \"basedOnTaskIds\": []}";
						});

		EstimateSuggestionResponse response =
				estimateSuggestionService.suggest(
						new EstimateSuggestionRequest("Draft memo", null, null));

		assertThat(transactionWasActive).isFalse();
		assertThat(response.minutes()).isEqualTo(90);
	}
}
