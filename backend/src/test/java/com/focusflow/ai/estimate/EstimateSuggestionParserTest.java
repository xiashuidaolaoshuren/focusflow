package com.focusflow.ai.estimate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.focusflow.ai.AiInvalidResponseException;
import org.junit.jupiter.api.Test;

class EstimateSuggestionParserTest {

	private final ObjectMapper objectMapper = new ObjectMapper();

	@Test
	void parse_readsMinutesReasonAndIdsFromAJsonObject() {
		String content =
				"{\"minutes\": 90, \"reason\": \" Similar writing tasks took about 90 minutes. \", \"basedOnTaskIds\": [12, 7]}";

		ParsedSuggestion parsed = EstimateSuggestionParser.parse(objectMapper, content);

		assertThat(parsed.minutes()).isEqualTo(90);
		assertThat(parsed.reason()).isEqualTo(" Similar writing tasks took about 90 minutes. ");
		assertThat(parsed.basedOnTaskIds())
				.containsExactly(java.math.BigInteger.valueOf(12), java.math.BigInteger.valueOf(7));
	}

	@Test
	void parse_rejectsNonJsonReplies() {
		assertThatThrownBy(() -> EstimateSuggestionParser.parse(objectMapper, "About ninety minutes"))
				.isInstanceOf(AiInvalidResponseException.class);
		assertThatThrownBy(() -> EstimateSuggestionParser.parse(objectMapper, ""))
				.isInstanceOf(AiInvalidResponseException.class);
		assertThatThrownBy(
						() ->
								EstimateSuggestionParser.parse(
										objectMapper,
										"{\"minutes\": 90, \"reason\": \"ok\", \"basedOnTaskIds\": []}"
												+ " hope that helps"))
				.isInstanceOf(AiInvalidResponseException.class);
		assertThatThrownBy(() -> EstimateSuggestionParser.parse(objectMapper, "[90]"))
				.isInstanceOf(AiInvalidResponseException.class);
	}

	@Test
	void parse_rejectsWrongFieldTypes() {
		assertThatThrownBy(
						() ->
								EstimateSuggestionParser.parse(
										objectMapper, "{\"reason\": \"ok\", \"basedOnTaskIds\": []}"))
				.isInstanceOf(AiInvalidResponseException.class);
		assertThatThrownBy(
						() ->
								EstimateSuggestionParser.parse(
										objectMapper, "{\"minutes\": 90, \"basedOnTaskIds\": []}"))
				.isInstanceOf(AiInvalidResponseException.class);
		assertThatThrownBy(
						() ->
								EstimateSuggestionParser.parse(
										objectMapper,
										"{\"minutes\": 90.5, \"reason\": \"ok\", \"basedOnTaskIds\": []}"))
				.isInstanceOf(AiInvalidResponseException.class);
		assertThatThrownBy(
						() ->
								EstimateSuggestionParser.parse(
										objectMapper,
										"{\"minutes\": \"ninety\", \"reason\": \"ok\", \"basedOnTaskIds\": []}"))
				.isInstanceOf(AiInvalidResponseException.class);
		assertThatThrownBy(
						() ->
								EstimateSuggestionParser.parse(
										objectMapper,
										"{\"minutes\": 90, \"reason\": \"ok\", \"basedOnTaskIds\": [\"12\"]}"))
				.isInstanceOf(AiInvalidResponseException.class);
		assertThatThrownBy(
						() ->
								EstimateSuggestionParser.parse(
										objectMapper,
										"{\"minutes\": 90, \"reason\": \"ok\", \"basedOnTaskIds\": 12}"))
				.isInstanceOf(AiInvalidResponseException.class);
	}

	@Test
	void parse_rejectsMinutesThatDoNotFitInAnInt() {
		assertThatThrownBy(
						() ->
								EstimateSuggestionParser.parse(
										objectMapper,
										"{\"minutes\": 4294967297, \"reason\": \"ok\", \"basedOnTaskIds\": []}"))
				.isInstanceOf(AiInvalidResponseException.class);
		assertThatThrownBy(
						() ->
								EstimateSuggestionParser.parse(
										objectMapper,
										"{\"minutes\": -4294967295, \"reason\": \"ok\", \"basedOnTaskIds\": []}"))
				.isInstanceOf(AiInvalidResponseException.class);
	}

	@Test
	void parse_rejectsAMissingOrNullIdList() {
		assertThatThrownBy(
						() ->
								EstimateSuggestionParser.parse(
										objectMapper, "{\"minutes\": 90, \"reason\": \"ok\"}"))
				.isInstanceOf(AiInvalidResponseException.class);
		assertThatThrownBy(
						() ->
								EstimateSuggestionParser.parse(
										objectMapper,
										"{\"minutes\": 90, \"reason\": \"ok\", \"basedOnTaskIds\": null}"))
				.isInstanceOf(AiInvalidResponseException.class);
		ParsedSuggestion parsed =
				EstimateSuggestionParser.parse(
						objectMapper,
						"{\"minutes\": 90, \"reason\": \"ok\", \"basedOnTaskIds\": []}");

		assertThat(parsed.basedOnTaskIds()).isEmpty();
	}
}
