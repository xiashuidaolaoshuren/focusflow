package com.focusflow.ai.estimate;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.focusflow.ai.AiInvalidResponseException;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

/** Parses the model's JSON reply; interpreting the values is the validator's job. */
public final class EstimateSuggestionParser {

	private EstimateSuggestionParser() {}

	public static ParsedSuggestion parse(ObjectMapper objectMapper, String content) {
		JsonNode root = readTree(objectMapper, content);
		JsonNode minutes = root.get("minutes");
		JsonNode reason = root.get("reason");
		if (minutes == null || !minutes.isIntegralNumber() || !minutes.canConvertToInt()
				|| reason == null || !reason.isTextual()) {
			throw invalid();
		}
		return new ParsedSuggestion(minutes.intValue(), reason.textValue(), readIds(root));
	}

	private static List<BigInteger> readIds(JsonNode root) {
		JsonNode ids = root.get("basedOnTaskIds");
		if (ids == null || ids.isNull() || !ids.isArray()) {
			throw invalid();
		}
		List<BigInteger> taskIds = new ArrayList<>();
		for (JsonNode id : ids) {
			if (!id.isIntegralNumber()) {
				throw invalid();
			}
			taskIds.add(id.bigIntegerValue());
		}
		return List.copyOf(taskIds);
	}

	private static JsonNode readTree(ObjectMapper objectMapper, String content) {
		if (content == null || content.isBlank()) {
			throw invalid();
		}
		JsonNode root;
		try {
			root =
					objectMapper
							.reader()
							.with(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
							.readTree(content);
		} catch (JsonProcessingException ex) {
			throw invalid();
		}
		if (root == null || !root.isObject()) {
			throw invalid();
		}
		return root;
	}

	private static AiInvalidResponseException invalid() {
		return new AiInvalidResponseException("AI provider returned an invalid response");
	}
}
