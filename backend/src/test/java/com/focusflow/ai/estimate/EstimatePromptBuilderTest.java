package com.focusflow.ai.estimate;

import static org.assertj.core.api.Assertions.assertThat;

import com.focusflow.ai.dto.EstimateSuggestionRequest;
import java.util.List;
import org.junit.jupiter.api.Test;

class EstimatePromptBuilderTest {

	@Test
	void build_includesTitleAndOneLinePerHistoryTask() {
		EstimateSuggestionRequest request =
				new EstimateSuggestionRequest("Write Q2 report", null, null);
		List<HistoryTask> history =
				List.of(
						new HistoryTask(12L, "Write Q1 report", 60, 95),
						new HistoryTask(7L, "Draft memo", 30, 40));

		String prompt = EstimatePromptBuilder.build(request, history);

		assertThat(prompt)
				.contains("Write Q2 report")
				.contains("H12: Write Q1 report | estimated=60 | actual=95")
				.contains("H7: Draft memo | estimated=30 | actual=40")
				.containsSubsequence("H12:", "H7:");
	}

	@Test
	void build_cutsDescriptionToFiveHundredCharacters() {
		String description = "d".repeat(600);
		EstimateSuggestionRequest request =
				new EstimateSuggestionRequest("Write Q2 report", description, null);

		String prompt = EstimatePromptBuilder.build(request, List.of());

		assertThat(prompt).contains("d".repeat(500));
		assertThat(prompt).doesNotContain("d".repeat(501));
	}

	@Test
	void build_omitsDescriptionWhenAbsent() {
		EstimateSuggestionRequest request =
				new EstimateSuggestionRequest("Write Q2 report", null, null);

		String prompt = EstimatePromptBuilder.build(request, List.of());

		assertThat(prompt).contains("Write Q2 report");
		assertThat(prompt).doesNotContain("null");
		assertThat(prompt).doesNotContain("Description:");
	}

	@Test
	void build_instructsAJsonOnlyReplyWithTheExactShape() {
		EstimateSuggestionRequest request =
				new EstimateSuggestionRequest("Write Q2 report", null, null);

		String prompt = EstimatePromptBuilder.build(request, List.of());

		assertThat(prompt)
				.contains("Reply with JSON only")
				.contains(
						"{\"minutes\": <int>, \"reason\": \"<text>\", \"basedOnTaskIds\": [<id>, ...]}");
	}
}
