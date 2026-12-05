package com.focusflow.ai.estimate;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.focusflow.ai.AiAssistAvailability;
import com.focusflow.ai.AiAssistDisabledException;
import com.focusflow.ai.AiRateLimiter;
import com.focusflow.ai.CompletionClient;
import com.focusflow.ai.dto.EstimateSuggestionRequest;
import com.focusflow.ai.dto.EstimateSuggestionResponse;
import com.focusflow.common.error.BadRequestException;
import com.focusflow.security.CurrentUser;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/** Orchestrates one estimate suggestion under a rate-limit reservation. */
@Service
public class EstimateSuggestionService {

	static final String FEATURE = "estimate";

	private final CurrentUser currentUser;
	private final EstimateHistoryQuery historyQuery;
	private final ObjectProvider<CompletionClient> clientProvider;
	private final AiAssistAvailability availability;
	private final AiRateLimiter rateLimiter;
	private final ObjectMapper objectMapper;
	private final MeterRegistry meterRegistry;

	public EstimateSuggestionService(
			CurrentUser currentUser,
			EstimateHistoryQuery historyQuery,
			ObjectProvider<CompletionClient> clientProvider,
			AiAssistAvailability availability,
			AiRateLimiter rateLimiter,
			ObjectMapper objectMapper,
			MeterRegistry meterRegistry) {
		this.currentUser = currentUser;
		this.historyQuery = historyQuery;
		this.clientProvider = clientProvider;
		this.availability = availability;
		this.rateLimiter = rateLimiter;
		this.objectMapper = objectMapper;
		this.meterRegistry = meterRegistry;
	}

	private static void requireValidKeyFields(EstimateSuggestionRequest request) {
		if (request == null || request.title() == null || request.title().isBlank()) {
			throw new BadRequestException("title must not be blank");
		}
		if (request.title().length() > 255) {
			throw new BadRequestException("title must be at most 255 characters");
		}
	}

	public EstimateSuggestionResponse suggest(EstimateSuggestionRequest request) {
		if (!availability.enabled()) {
			throw new AiAssistDisabledException();
		}
		requireValidKeyFields(request);
		CompletionClient client = clientProvider.getIfAvailable();
		if (client == null) {
			throw new AiAssistDisabledException();
		}
		long ownerId = currentUser.getCurrentUser().id();
		AiRateLimiter.Reservation reservation = rateLimiter.reserve(ownerId);
		try {
			List<HistoryTask> history = historyQuery.forOwner(ownerId, request.excludeTaskId());
			String prompt = EstimatePromptBuilder.build(request, history);
			String content = client.complete(FEATURE, prompt);
			ValidatedSuggestion suggestion =
					EstimateSuggestionValidator.validate(
							EstimateSuggestionParser.parse(objectMapper, content), history);
			countDroppedBasis(suggestion.droppedBasedOnCount());
			reservation.commit();
			return new EstimateSuggestionResponse(
					suggestion.minutes(), suggestion.reason(), suggestion.basedOn());
		} finally {
			reservation.release();
		}
	}

	private void countDroppedBasis(int dropped) {
		Counter.builder("focusflow.ai.estimate.basis_dropped")
				.register(meterRegistry)
				.increment(dropped);
	}
}
