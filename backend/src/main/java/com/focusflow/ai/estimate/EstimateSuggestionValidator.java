package com.focusflow.ai.estimate;

import com.focusflow.ai.AiInvalidResponseException;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

/** Pure validation of a parsed suggestion; throws when the reply cannot be shown. */
public final class EstimateSuggestionValidator {

	private EstimateSuggestionValidator() {}

	public static ValidatedSuggestion validate(
			ParsedSuggestion parsed, List<HistoryTask> history) {
		List<BasedOn> basedOn = new ArrayList<>();
		int dropped = 0;
		for (BigInteger taskId : parsed.basedOnTaskIds()) {
			HistoryTask task = findByTaskId(history, taskId);
			if (task == null) {
				dropped++;
			} else {
				basedOn.add(
						new BasedOn(
								task.taskId(),
								task.title(),
								task.estimatedMinutes(),
								task.actualMinutes()));
			}
		}
		return new ValidatedSuggestion(
				roundedMinutes(parsed.minutes()),
				validReason(parsed.reason()),
				List.copyOf(basedOn),
				dropped);
	}

	private static HistoryTask findByTaskId(List<HistoryTask> history, BigInteger taskId) {
		for (HistoryTask task : history) {
			if (BigInteger.valueOf(task.taskId()).equals(taskId)) {
				return task;
			}
		}
		return null;
	}

	private static String validReason(String reason) {
		String trimmed = reason.strip();
		if (trimmed.isEmpty()) {
			throw new AiInvalidResponseException("AI provider returned an invalid response");
		}
		if (trimmed.codePointCount(0, trimmed.length()) <= 280) {
			return trimmed;
		}
		return trimmed.substring(0, trimmed.offsetByCodePoints(0, 280));
	}

	private static int roundedMinutes(int minutes) {
		if (minutes < 1 || minutes > 2400) {
			throw new AiInvalidResponseException("AI provider returned an invalid response");
		}
		int rounded = Math.round(minutes / 5.0f) * 5;
		return Math.max(5, rounded);
	}
}
