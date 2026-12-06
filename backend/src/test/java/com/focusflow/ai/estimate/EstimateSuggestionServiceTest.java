package com.focusflow.ai.estimate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.focusflow.ai.AiAssistAvailability;
import com.focusflow.ai.AiAssistDisabledException;
import com.focusflow.ai.AiInvalidResponseException;
import com.focusflow.ai.AiRateLimitProperties;
import com.focusflow.ai.AiRateLimitedException;
import com.focusflow.ai.AiRateLimiter;
import com.focusflow.ai.CompletionClient;
import com.focusflow.ai.OpenAiProperties;
import com.focusflow.ai.AiProviderException;
import com.focusflow.ai.dto.EstimateSuggestionRequest;
import com.focusflow.ai.dto.EstimateSuggestionResponse;
import com.focusflow.common.error.BadRequestException;
import com.focusflow.security.CurrentUser;
import com.focusflow.security.UserContext;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

class EstimateSuggestionServiceTest {

	private static final long OWNER_ID = 7L;
	private static final String VALID_REPLY =
			"{\"minutes\": 83, \"reason\": \"ok\", \"basedOnTaskIds\": [12]}";

	private CurrentUser currentUser;
	private EstimateHistoryQuery historyQuery;
	private CompletionClient client;
	private ObjectProvider<CompletionClient> provider;
	private AiRateLimiter rateLimiter;
	private SimpleMeterRegistry meterRegistry;
	private EstimateSuggestionService service;
	private final List<HistoryTask> history =
			List.of(new HistoryTask(12L, "Write Q1 report", 60, 95));

	@BeforeEach
	@SuppressWarnings("unchecked")
	void setUp() {
		currentUser = mock(CurrentUser.class);
		historyQuery = mock(EstimateHistoryQuery.class);
		client = mock(CompletionClient.class);
		provider = mock(ObjectProvider.class);
		when(provider.getIfAvailable()).thenReturn(client);
		when(currentUser.getCurrentUser()).thenReturn(new UserContext(OWNER_ID, "a@b.c", "owner"));
		when(historyQuery.forOwner(OWNER_ID, null)).thenReturn(history);
		when(client.complete(eq("estimate"), anyString())).thenReturn(VALID_REPLY);
		rateLimiter = new AiRateLimiter(new AiRateLimitProperties(1), Clock.systemUTC());
		meterRegistry = new SimpleMeterRegistry();
		service = serviceWith(availability("test-key"));
	}

	@SuppressWarnings("unchecked")
	private EstimateSuggestionService serviceWith(AiAssistAvailability availability) {
		return new EstimateSuggestionService(
				currentUser,
				historyQuery,
				provider,
				availability,
				rateLimiter,
				new ObjectMapper(),
				meterRegistry);
	}

	@Test
	void suggest_returnsTheValidatedSuggestionAndConsumesOneSlot() {
		EstimateSuggestionResponse response =
				service.suggest(new EstimateSuggestionRequest("Write Q2 report", null, null));

		assertThat(response.minutes()).isEqualTo(85);
		assertThat(response.reason()).isEqualTo("ok");
		assertThat(response.basedOn())
				.containsExactly(new BasedOn(12L, "Write Q1 report", 60, 95));
		verify(client)
				.complete(
						eq("estimate"),
						org.mockito.ArgumentMatchers.contains("H12: Write Q1 report | estimated=60 | actual=95"));

		assertThatThrownBy(
						() ->
								service.suggest(
										new EstimateSuggestionRequest("Write Q2 report", null, null)))
				.isInstanceOf(AiRateLimitedException.class);
	}

	@Test
	void suggest_throwsWhenAssistIsDisabledBeforeAnyOtherWork() {
		EstimateSuggestionService disabled = serviceWith(availability(" "));

		assertThatThrownBy(
						() ->
								disabled.suggest(
										new EstimateSuggestionRequest("Write Q2 report", null, null)))
				.isInstanceOf(AiAssistDisabledException.class);

		verifyNoInteractions(currentUser, historyQuery, client);
		assertThat(rateLimiter.reserve(OWNER_ID)).isNotNull();
	}

	@Test
	void suggest_rejectsInvalidRequestsBeforeReserving() {
		assertThatThrownBy(() -> service.suggest(null))
				.isInstanceOf(BadRequestException.class);
		assertThatThrownBy(
						() -> service.suggest(new EstimateSuggestionRequest("  ", null, null)))
				.isInstanceOf(BadRequestException.class);
		assertThatThrownBy(
						() ->
								service.suggest(
										new EstimateSuggestionRequest("t".repeat(256), null, null)))
				.isInstanceOf(BadRequestException.class);

		verifyNoInteractions(client);
		assertThat(rateLimiter.reserve(OWNER_ID)).isNotNull();
	}

	@Test
	void suggest_releasesTheSlotWhenTheProviderFails() {
		when(client.complete(eq("estimate"), anyString()))
				.thenThrow(new AiProviderException("AI provider request failed"));

		assertThatThrownBy(
						() ->
								service.suggest(
										new EstimateSuggestionRequest("Write Q2 report", null, null)))
				.isInstanceOf(AiProviderException.class);

		when(client.complete(eq("estimate"), anyString())).thenReturn(VALID_REPLY);
		assertThat(
						service.suggest(
										new EstimateSuggestionRequest("Write Q2 report", null, null))
								.minutes())
				.isEqualTo(85);
	}

	@Test
	void suggest_releasesTheSlotAndNeverCommitsAnInvalidReply() {
		when(client.complete(eq("estimate"), anyString())).thenReturn("About ninety minutes");

		assertThatThrownBy(
						() ->
								service.suggest(
										new EstimateSuggestionRequest("Write Q2 report", null, null)))
				.isInstanceOf(AiInvalidResponseException.class);

		when(client.complete(eq("estimate"), anyString())).thenReturn(VALID_REPLY);
		assertThat(
						service.suggest(
										new EstimateSuggestionRequest("Write Q2 report", null, null))
								.minutes())
				.isEqualTo(85);
	}

	@Test
	void suggest_stillCallsTheProviderWithNoHistory() {
		when(historyQuery.forOwner(OWNER_ID, null)).thenReturn(List.of());
		when(client.complete(eq("estimate"), anyString()))
				.thenReturn("{\"minutes\": 120, \"reason\": \"ok\", \"basedOnTaskIds\": []}");

		EstimateSuggestionResponse response =
				service.suggest(new EstimateSuggestionRequest("Write Q2 report", null, null));

		assertThat(response.minutes()).isEqualTo(120);
		assertThat(response.basedOn()).isEmpty();
		verify(client)
				.complete(eq("estimate"), org.mockito.ArgumentMatchers.contains("Write Q2 report"));
	}

	@Test
	void suggest_dropsOversizedBasisIdsWithoutMatchingTheirLowBits() {
		when(client.complete(eq("estimate"), anyString()))
				.thenReturn(
						"{\"minutes\": 83, \"reason\": \"ok\", \"basedOnTaskIds\": "
								+ "[12, 18446744073709551628, -18446744073709551604, 18446744073709551628]}");

		EstimateSuggestionResponse response =
				service.suggest(new EstimateSuggestionRequest("Write Q2 report", null, null));

		assertThat(response.basedOn())
				.containsExactly(new BasedOn(12L, "Write Q1 report", 60, 95));
		assertThat(meterRegistry.counter("focusflow.ai.estimate.basis_dropped").count())
				.isEqualTo(3.0);
		assertThatThrownBy(
						() -> service.suggest(new EstimateSuggestionRequest("Write Q2 report", null, null)))
				.isInstanceOf(AiRateLimitedException.class);
	}

	@Test
	void suggest_countsDroppedBasisIds() {
		when(client.complete(eq("estimate"), anyString()))
				.thenReturn(
						"{\"minutes\": 83, \"reason\": \"ok\", \"basedOnTaskIds\": [12, 99]}");

		service.suggest(new EstimateSuggestionRequest("Write Q2 report", null, null));

		assertThat(meterRegistry.counter("focusflow.ai.estimate.basis_dropped").count())
				.isEqualTo(1.0);
	}

	@Test
	@SuppressWarnings("unchecked")
	void suggest_throwsAsDisabledWhenNoClientBeanIsAvailable() {
		ObjectProvider<CompletionClient> empty = mock(ObjectProvider.class);
		EstimateSuggestionService withoutClient =
				new EstimateSuggestionService(
						currentUser,
						historyQuery,
						empty,
						availability("test-key"),
						rateLimiter,
						new ObjectMapper(),
						meterRegistry);

		assertThatThrownBy(
						() ->
								withoutClient.suggest(
										new EstimateSuggestionRequest("Write Q2 report", null, null)))
				.isInstanceOf(AiAssistDisabledException.class);
		assertThat(rateLimiter.reserve(OWNER_ID)).isNotNull();
	}

	static AiAssistAvailability availability(String apiKey) {
		return new AiAssistAvailability(
				new OpenAiProperties(apiKey, "model", null, null, null, 1, null, null));
	}
}
