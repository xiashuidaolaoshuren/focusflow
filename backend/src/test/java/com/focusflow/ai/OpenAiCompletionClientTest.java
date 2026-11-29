package com.focusflow.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.net.ConnectException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.response.MockRestResponseCreators;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

class OpenAiCompletionClientTest {

	private static final String BASE_URL = "https://api.deepseek.com/v1";

	private MockRestServiceServer mockServer;
	private OpenAiCompletionClient client;
	private SimpleMeterRegistry meterRegistry;

	@BeforeEach
	void setUp() {
		meterRegistry = new SimpleMeterRegistry();
		client =
				createClient(
						new OpenAiProperties(
								"test-api-key", "deepseek-chat", BASE_URL, null, null, 1, null, null));
	}

	private OpenAiCompletionClient createClient(OpenAiProperties properties) {
		return createClient(properties, duration -> {});
	}

	private OpenAiCompletionClient createClient(OpenAiProperties properties, Sleeper sleeper) {
		RestClient.Builder builder = RestClient.builder();
		mockServer = MockRestServiceServer.bindTo(builder).build();
		RestClient restClient = builder.baseUrl(BASE_URL).build();
		return new OpenAiCompletionClient(
				restClient, properties, new ObjectMapper(), sleeper, meterRegistry);
	}

	@Test
	void complete_returnsAssistantContentUnchanged() {
		mockServer
				.expect(requestTo(BASE_URL + "/chat/completions"))
				.andExpect(method(HttpMethod.POST))
				.andExpect(header("Authorization", "Bearer test-api-key"))
				.andExpect(
						content()
								.json(
										"""
										{
										  "model": "deepseek-chat",
										  "messages": [
										    {
										      "role": "user",
										      "content": "hello"
										    }
										  ]
										}
										"""))
				.andRespond(
						withSuccess(
								"""
								{
								  "choices": [
								    {
								      "message": {
								        "content": "world"
								      }
								    }
								  ]
								}
								""",
								MediaType.APPLICATION_JSON));

		String result = client.complete("estimate", "hello");

		assertThat(result).isEqualTo("world");
		mockServer.verify();
	}

	@Test
	void complete_returnsNonJsonContentWithoutParsing() {
		expectChatCompletionResponse("not-json");

		String result = client.complete("estimate", "prompt");

		assertThat(result).isEqualTo("not-json");
		mockServer.verify();
	}

	@Test
	void complete_whenChoicesEmpty_throwsAiProviderException() {
		mockServer
				.expect(requestTo(BASE_URL + "/chat/completions"))
				.andExpect(method(HttpMethod.POST))
				.andRespond(
						withSuccess(
								"""
								{"choices":[]}
								""",
								MediaType.APPLICATION_JSON));

		assertThatThrownBy(() -> client.complete("estimate", "prompt"))
				.isInstanceOf(AiProviderException.class)
				.hasMessage("AI provider returned no choices");

		mockServer.verify();
	}

	@Test
	void complete_whenProviderReturnsEmptyBody_throwsAiProviderException() {
		mockServer
				.expect(requestTo(BASE_URL + "/chat/completions"))
				.andExpect(method(HttpMethod.POST))
				.andRespond(withSuccess());

		assertThatThrownBy(() -> client.complete("estimate", "prompt"))
				.isInstanceOf(AiProviderException.class)
				.hasMessage("AI provider returned no message body");

		Timer timer =
				meterRegistry
						.find("focusflow.ai.requests")
						.tag("feature", "estimate")
						.tag("outcome", "failure")
						.timer();
		assertThat(timer).isNotNull();
		assertThat(timer.count()).isEqualTo(1);

		mockServer.verify();
	}

	@Test
	void complete_whenChoiceHasNoUsableMessage_throwsAiProviderException() {
		expectMalformedEnvelope(
				"""
				{"choices":[{}]}
				""");
		expectMalformedEnvelope(
				"""
				{"choices":[null]}
				""");
		expectMalformedEnvelope(
				"""
				{"choices":[{"message":{}}]}
				""");

		assertMalformedEnvelopeRejected();
		assertMalformedEnvelopeRejected();
		assertMalformedEnvelopeRejected();

		Timer timer =
				meterRegistry
						.find("focusflow.ai.requests")
						.tag("feature", "estimate")
						.tag("outcome", "failure")
						.timer();
		assertThat(timer).isNotNull();
		assertThat(timer.count()).isEqualTo(3);

		mockServer.verify();
	}

	private void expectMalformedEnvelope(String responseJson) {
		mockServer
				.expect(requestTo(BASE_URL + "/chat/completions"))
				.andExpect(method(HttpMethod.POST))
				.andRespond(withSuccess(responseJson, MediaType.APPLICATION_JSON));
	}

	private void assertMalformedEnvelopeRejected() {
		assertThatThrownBy(() -> client.complete("estimate", "prompt"))
				.isInstanceOf(AiProviderException.class)
				.hasMessage("AI provider returned no message content");
	}

	@Test
	void complete_recordsSuccessTimerWithFeatureTag() {
		expectChatCompletionResponse("ok");

		client.complete("estimate", "prompt");

		Timer timer =
				meterRegistry.find("focusflow.ai.requests").tag("feature", "estimate").tag("outcome", "success").timer();
		assertThat(timer).isNotNull();
		assertThat(timer.count()).isEqualTo(1);
		assertThat(meterRegistry.find("focusflow.ai.generate").timer()).isNull();
	}

	@Test
	void complete_recordsRetryCounterWithFeatureTag() {
		client =
				createClient(
						new OpenAiProperties(
								"test-api-key",
								"deepseek-chat",
								BASE_URL,
								null,
								null,
								2,
								Duration.ZERO,
								Duration.ZERO));

		mockServer
				.expect(requestTo(BASE_URL + "/chat/completions"))
				.andExpect(method(HttpMethod.POST))
				.andRespond(
						MockRestResponseCreators.withStatus(HttpStatus.TOO_MANY_REQUESTS)
								.header("Retry-After", "1")
								.body("rate limited")
								.contentType(MediaType.APPLICATION_JSON));
		expectChatCompletionResponse("ok");

		client.complete("estimate", "prompt");

		assertThat(
						meterRegistry
								.find("focusflow.ai.retries")
								.tag("feature", "estimate")
								.tag("reason", "429")
								.counter()
								.count())
				.isEqualTo(1.0);
	}

	@Test
	void complete_recordsExhaustedFailureCounterWithFeatureTag() {
		client =
				createClient(
						new OpenAiProperties(
								"test-api-key",
								"deepseek-chat",
								BASE_URL,
								null,
								null,
								2,
								Duration.ZERO,
								Duration.ZERO));

		mockServer
				.expect(requestTo(BASE_URL + "/chat/completions"))
				.andExpect(method(HttpMethod.POST))
				.andRespond(
						httpRequest -> {
							throw new ResourceAccessException(
									"Connection refused", new ConnectException("Connection refused"));
						});
		mockServer
				.expect(requestTo(BASE_URL + "/chat/completions"))
				.andExpect(method(HttpMethod.POST))
				.andRespond(
						httpRequest -> {
							throw new ResourceAccessException(
									"Connection refused", new ConnectException("Connection refused"));
						});

		assertThatThrownBy(() -> client.complete("estimate", "prompt")).isInstanceOf(AiProviderException.class);

		assertThat(
						meterRegistry
								.find("focusflow.ai.failures")
								.tag("feature", "estimate")
								.tag("outcome", "exhausted")
								.counter()
								.count())
				.isEqualTo(1.0);
	}

	@Test
	void complete_retriesOnConnectFailure_thenSucceeds() {
		client =
				createClient(
						new OpenAiProperties(
								"test-api-key",
								"deepseek-chat",
								BASE_URL,
								null,
								null,
								2,
								Duration.ZERO,
								Duration.ZERO));

		mockServer
				.expect(requestTo(BASE_URL + "/chat/completions"))
				.andExpect(method(HttpMethod.POST))
				.andRespond(
						httpRequest -> {
							throw new ResourceAccessException(
									"Connection refused", new ConnectException("Connection refused"));
						});
		expectChatCompletionResponse("after-retry");

		assertThat(client.complete("estimate", "prompt")).isEqualTo("after-retry");
		mockServer.verify();
	}

	@Test
	void complete_retriesOn429WithRetryAfter_thenSucceeds() {
		client =
				createClient(
						new OpenAiProperties(
								"test-api-key",
								"deepseek-chat",
								BASE_URL,
								null,
								null,
								2,
								Duration.ZERO,
								Duration.ZERO));

		mockServer
				.expect(requestTo(BASE_URL + "/chat/completions"))
				.andExpect(method(HttpMethod.POST))
				.andRespond(
						MockRestResponseCreators.withStatus(HttpStatus.TOO_MANY_REQUESTS)
								.header("Retry-After", "1")
								.body("rate limited")
								.contentType(MediaType.APPLICATION_JSON));
		expectChatCompletionResponse("ok");

		assertThat(client.complete("estimate", "prompt")).isEqualTo("ok");
		mockServer.verify();
	}

	@Test
	void complete_retriesOn429_capsRetryAfterAtMaxRetryAfter() {
		List<Duration> sleptDurations = new ArrayList<>();
		client =
				createClient(
						new OpenAiProperties(
								"test-api-key",
								"deepseek-chat",
								BASE_URL,
								null,
								null,
								2,
								Duration.ZERO,
								Duration.ofSeconds(5)),
						sleptDurations::add);

		mockServer
				.expect(requestTo(BASE_URL + "/chat/completions"))
				.andExpect(method(HttpMethod.POST))
				.andRespond(
						MockRestResponseCreators.withStatus(HttpStatus.TOO_MANY_REQUESTS)
								.header("Retry-After", "9999")
								.body("rate limited")
								.contentType(MediaType.APPLICATION_JSON));
		expectChatCompletionResponse("ok");

		client.complete("estimate", "prompt");

		assertThat(sleptDurations).containsExactly(Duration.ofSeconds(5));
		mockServer.verify();
	}

	@Test
	void complete_retriesOn502_thenSucceeds() {
		assertRetriesOnTransientServerErrorThenSucceeds(HttpStatus.BAD_GATEWAY);
	}

	@Test
	void complete_retriesOn503_thenSucceeds() {
		assertRetriesOnTransientServerErrorThenSucceeds(HttpStatus.SERVICE_UNAVAILABLE);
	}

	@Test
	void complete_retriesOn504_thenSucceeds() {
		assertRetriesOnTransientServerErrorThenSucceeds(HttpStatus.GATEWAY_TIMEOUT);
	}

	@Test
	void complete_doesNotRetryOnReadTimeout() {
		client =
				createClient(
						new OpenAiProperties(
								"test-api-key",
								"deepseek-chat",
								BASE_URL,
								null,
								null,
								2,
								Duration.ZERO,
								Duration.ZERO));

		mockServer
				.expect(requestTo(BASE_URL + "/chat/completions"))
				.andExpect(method(HttpMethod.POST))
				.andRespond(
						httpRequest -> {
							throw new ResourceAccessException(
									"Read timed out", new java.net.SocketTimeoutException("Read timed out"));
						});

		assertThatThrownBy(() -> client.complete("estimate", "prompt"))
				.isInstanceOf(AiProviderException.class)
				.hasMessageContaining("AI provider request failed");

		mockServer.verify();
	}

	@Test
	void complete_doesNotRetryOn500() {
		client =
				createClient(
						new OpenAiProperties(
								"test-api-key",
								"deepseek-chat",
								BASE_URL,
								null,
								null,
								2,
								Duration.ZERO,
								Duration.ZERO));

		mockServer
				.expect(requestTo(BASE_URL + "/chat/completions"))
				.andExpect(method(HttpMethod.POST))
				.andRespond(MockRestResponseCreators.withServerError());

		assertThatThrownBy(() -> client.complete("estimate", "prompt")).isInstanceOf(AiProviderException.class);

		mockServer.verify();
	}

	@Test
	void complete_doesNotRetryOn401() {
		client =
				createClient(
						new OpenAiProperties(
								"test-api-key",
								"deepseek-chat",
								BASE_URL,
								null,
								null,
								2,
								Duration.ZERO,
								Duration.ZERO));

		mockServer
				.expect(requestTo(BASE_URL + "/chat/completions"))
				.andExpect(method(HttpMethod.POST))
				.andRespond(
						MockRestResponseCreators.withStatus(HttpStatus.UNAUTHORIZED)
								.body("unauthorized")
								.contentType(MediaType.APPLICATION_JSON));

		assertThatThrownBy(() -> client.complete("estimate", "prompt")).isInstanceOf(AiProviderException.class);

		mockServer.verify();
	}

	@Test
	void complete_whenProviderReturnsHttpError_throwsAiProviderExceptionWithSafeMessage() {
		mockServer
				.expect(requestTo(BASE_URL + "/chat/completions"))
				.andExpect(method(HttpMethod.POST))
				.andRespond(MockRestResponseCreators.withServerError());

		assertThatThrownBy(() -> client.complete("estimate", "prompt"))
				.isInstanceOf(AiProviderException.class)
				.hasMessageContaining("AI provider request failed")
				.hasMessageNotContaining("test-api-key");

		mockServer.verify();
	}

	private void assertRetriesOnTransientServerErrorThenSucceeds(HttpStatus status) {
		client =
				createClient(
						new OpenAiProperties(
								"test-api-key",
								"deepseek-chat",
								BASE_URL,
								null,
								null,
								2,
								Duration.ZERO,
								Duration.ZERO));

		mockServer
				.expect(requestTo(BASE_URL + "/chat/completions"))
				.andExpect(method(HttpMethod.POST))
				.andRespond(MockRestResponseCreators.withStatus(status).body("transient").contentType(MediaType.APPLICATION_JSON));
		expectChatCompletionResponse("ok");

		assertThat(client.complete("estimate", "prompt")).isEqualTo("ok");
		mockServer.verify();
	}

	private void expectChatCompletionResponse(String messageContent) {
		String escapedContent =
				messageContent.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
		mockServer
				.expect(requestTo(BASE_URL + "/chat/completions"))
				.andExpect(method(HttpMethod.POST))
				.andRespond(
						withSuccess(
								"""
								{
								  "choices": [
								    {
								      "message": {
								        "content": "%s"
								      }
								    }
								  ]
								}
								"""
										.formatted(escapedContent),
								MediaType.APPLICATION_JSON));
	}
}
