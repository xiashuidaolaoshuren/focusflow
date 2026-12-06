package com.focusflow.ai.estimate;

import com.focusflow.ai.dto.EstimateSuggestionRequest;
import java.util.List;

/** Pure prompt construction; never touches the provider. */
public final class EstimatePromptBuilder {

	private EstimatePromptBuilder() {}

	public static String build(EstimateSuggestionRequest request, List<HistoryTask> history) {
		StringBuilder prompt = new StringBuilder(request.title());
		if (request.description() != null && !request.description().isBlank()) {
			prompt.append("\nDescription: ").append(cut(request.description(), 500));
		}
		for (HistoryTask task : history) {
			prompt.append('\n').append(historyLine(task));
		}
		prompt.append(
				"\nReply with JSON only: {\"minutes\": <int>, \"reason\": \"<text>\", \"basedOnTaskIds\": [<id>, ...]}");
		return prompt.toString();
	}

	private static String cut(String text, int maxCodePoints) {
		if (text.codePointCount(0, text.length()) <= maxCodePoints) {
			return text;
		}
		return text.substring(0, text.offsetByCodePoints(0, maxCodePoints));
	}

	private static String historyLine(HistoryTask task) {
		return "H"
				+ task.taskId()
				+ ": "
				+ task.title()
				+ " | estimated="
				+ task.estimatedMinutes()
				+ " | actual="
				+ task.actualMinutes();
	}
}
