package com.focusflow.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

public class OpenAiCompletionClient implements CompletionClient {

	private static final String CHAT_COMPLETIONS_PATH = "/chat/completions";

	private final RestClient restClient;
	private final OpenAiProperties properties;
	private final ObjectMapper objectMapper;
	private final Sleeper sleeper;
	private final MeterRegistry meterRegistry;

	public OpenAiCompletionClient(
			RestClient openAiRestClient,
			OpenAiProperties properties,
			ObjectMapper objectMapper,
			Sleeper sleeper,
			MeterRegistry meterRegistry) {
		this.restClient = openAiRestClient;
		this.properties = properties;
		this.objectMapper = objectMapper;
		this.sleeper = sleeper;
		this.meterRegistry = meterRegistry;
	}

	@Override
	public String complete(String feature, String prompt) {
		Timer.Sample sample = Timer.start(meterRegistry);
		Map<String, Object> requestBody =
				Map.of(
						"model",
						properties.model(),
						"messages",
						List.of(Map.of("role", "user", "content", prompt)));

		RestClientException lastException = null;
		try {
			for (int attempt = 1; attempt <= properties.maxAttempts(); attempt++) {
				try {
					String responseBody =
							restClient
									.post()
									.uri(CHAT_COMPLETIONS_PATH)
									.header("Authorization", "Bearer " + properties.apiKey())
									.contentType(MediaType.APPLICATION_JSON)
									.body(requestBody)
									.retrieve()
									.body(String.class);
					String content = parseAssistantContent(responseBody);
					recordRequestOutcome(sample, feature, "success");
					return content;
				} catch (RestClientException ex) {
					lastException = ex;
					if (!isRetryable(ex) || attempt >= properties.maxAttempts()) {
						recordRequestOutcome(sample, feature, "failure");
						recordFailureCounter(feature, ex, isRetryable(ex) && attempt >= properties.maxAttempts());
						throw new AiProviderException("AI provider request failed", ex);
					}
					recordRetryCounter(feature, ex);
					sleepBeforeRetry(ex);
				}
			}

			recordRequestOutcome(sample, feature, "failure");
			recordFailureCounter(feature, lastException, true);
			throw new AiProviderException("AI provider request failed", lastException);
		} catch (AiProviderException ex) {
			if (!(ex.getCause() instanceof RestClientException)) {
				recordRequestOutcome(sample, feature, "failure");
			}
			throw ex;
		}
	}

	private void recordRequestOutcome(Timer.Sample sample, String feature, String outcome) {
		sample.stop(
				Timer.builder("focusflow.ai.requests")
						.tag("feature", feature)
						.tag("outcome", outcome)
						.register(meterRegistry));
	}

	private void recordRetryCounter(String feature, RestClientException ex) {
		Counter.builder("focusflow.ai.retries")
				.tag("feature", feature)
				.tag("reason", retryReason(ex))
				.register(meterRegistry)
				.increment();
	}

	private void recordFailureCounter(String feature, RestClientException ex, boolean exhausted) {
		Counter.builder("focusflow.ai.failures")
				.tag("feature", feature)
				.tag("outcome", exhausted ? "exhausted" : "non_retryable")
				.register(meterRegistry)
				.increment();
	}

	private String retryReason(RestClientException ex) {
		if (ex instanceof HttpClientErrorException clientError) {
			return String.valueOf(clientError.getStatusCode().value());
		}
		if (ex instanceof HttpServerErrorException serverError) {
			return String.valueOf(serverError.getStatusCode().value());
		}
		return "connect";
	}

	private void sleepBeforeRetry(RestClientException ex) {
		try {
			sleeper.sleep(resolveRetryDelay(ex));
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			throw new AiProviderException("AI provider request interrupted", interrupted);
		}
	}

	private Duration resolveRetryDelay(RestClientException ex) {
		if (ex instanceof HttpClientErrorException.TooManyRequests tooManyRequests) {
			String retryAfterHeader = tooManyRequests.getResponseHeaders().getFirst("Retry-After");
			if (retryAfterHeader != null) {
				try {
					long retryAfterSeconds = Long.parseLong(retryAfterHeader.trim());
					Duration retryAfter = Duration.ofSeconds(retryAfterSeconds);
					return retryAfter.compareTo(properties.maxRetryAfter()) > 0
							? properties.maxRetryAfter()
							: retryAfter;
				} catch (NumberFormatException ignored) {
					// fall through to default retry delay
				}
			}
		}
		return properties.retryDelay();
	}

	private boolean isRetryable(RestClientException ex) {
		if (ex instanceof HttpClientErrorException clientError) {
			return clientError.getStatusCode().value() == 429;
		}
		if (ex instanceof HttpServerErrorException serverError) {
			int status = serverError.getStatusCode().value();
			return status == 502 || status == 503 || status == 504;
		}
		if (ex instanceof ResourceAccessException resourceAccessException) {
			Throwable cause = resourceAccessException.getCause();
			if (cause instanceof SocketTimeoutException) {
				return false;
			}
			return cause instanceof ConnectException;
		}
		return false;
	}

	private String parseAssistantContent(String responseBody) {
		if (responseBody == null) {
			throw new AiProviderException("AI provider returned no message body");
		}
		try {
			ChatCompletionResponse completionResponse =
					objectMapper.readValue(responseBody, ChatCompletionResponse.class);
			if (completionResponse.choices() == null || completionResponse.choices().isEmpty()) {
				throw new AiProviderException("AI provider returned no choices");
			}
			ChatCompletionChoice firstChoice = completionResponse.choices().getFirst();
			ChatCompletionMessage message = firstChoice == null ? null : firstChoice.message();
			String content = message == null ? null : message.content();
			if (content == null) {
				throw new AiProviderException("AI provider returned no message content");
			}
			return content;
		} catch (JsonProcessingException ex) {
			throw new AiProviderException("AI provider returned invalid JSON", ex);
		}
	}

	private record ChatCompletionResponse(List<ChatCompletionChoice> choices) {}

	private record ChatCompletionChoice(ChatCompletionMessage message) {}

	private record ChatCompletionMessage(String content) {}
}
