package com.focusflow.ai.estimate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.focusflow.ai.AiInvalidResponseException;
import java.util.List;
import org.junit.jupiter.api.Test;

class EstimateSuggestionValidatorTest {

	@Test
	void validate_roundsMinutesToTheNearestFive() {
		assertThat(validate(new ParsedSuggestion(83, "ok", List.of())).minutes()).isEqualTo(85);
		assertThat(validate(new ParsedSuggestion(82, "ok", List.of())).minutes()).isEqualTo(80);
	}

	@Test
	void validate_liftsMinutesBelowFiveToFive() {
		assertThat(validate(new ParsedSuggestion(1, "ok", List.of())).minutes()).isEqualTo(5);
		assertThat(validate(new ParsedSuggestion(4, "ok", List.of())).minutes()).isEqualTo(5);
	}

	@Test
	void validate_rejectsMinutesOutsideOneToTwentyFourHundred() {
		assertThatThrownBy(() -> validate(new ParsedSuggestion(0, "ok", List.of())))
				.isInstanceOf(AiInvalidResponseException.class);
		assertThatThrownBy(() -> validate(new ParsedSuggestion(-5, "ok", List.of())))
				.isInstanceOf(AiInvalidResponseException.class);
		assertThatThrownBy(() -> validate(new ParsedSuggestion(2401, "ok", List.of())))
				.isInstanceOf(AiInvalidResponseException.class);
	}

	@Test
	void validate_trimsAndCutsTheReason() {
		String reason = "  " + "r".repeat(300) + "  ";

		String validated = validate(new ParsedSuggestion(90, reason, List.of())).reason();

		assertThat(validated).startsWith("r").hasSize(280);
	}

	@Test
	void validate_rejectsABlankReason() {
		assertThatThrownBy(() -> validate(new ParsedSuggestion(90, "   ", List.of())))
				.isInstanceOf(AiInvalidResponseException.class);
		assertThatThrownBy(() -> validate(new ParsedSuggestion(90, " ", List.of())))
				.isInstanceOf(AiInvalidResponseException.class);
		assertThat(
						validate(new ParsedSuggestion(90, " Writing ", List.of())).reason())
				.isEqualTo("Writing");
	}

	@Test
	void validate_dropsAndCountsUnknownIdsAndBuildsBasisFromHistory() {
		List<HistoryTask> history =
				List.of(
						new HistoryTask(12L, "Write Q1 report", 60, 95),
						new HistoryTask(7L, "Draft memo", 30, 40));

		ValidatedSuggestion result =
				EstimateSuggestionValidator.validate(
						new ParsedSuggestion(
								90,
								"ok",
								List.of(
										java.math.BigInteger.valueOf(12),
										java.math.BigInteger.valueOf(99))),
						history);

		assertThat(result.basedOn())
				.containsExactly(new BasedOn(12L, "Write Q1 report", 60, 95));
		assertThat(result.droppedBasedOnCount()).isEqualTo(1);
	}

	private static ValidatedSuggestion validate(ParsedSuggestion parsed) {
		return EstimateSuggestionValidator.validate(parsed, List.of());
	}
}
