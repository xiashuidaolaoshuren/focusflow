package com.focusflow.ai.estimate;

import static org.assertj.core.api.Assertions.assertThat;

import com.focusflow.effort.PerformedWorkActual;
import com.focusflow.task.TaskHistoryCandidate;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class EstimateHistorySelectorTest {

	private static final Instant RECORDED_AT = Instant.parse("2026-10-05T10:00:00Z");

	@Test
	void select_returnsKnownActualAndOmitsTaskWithNoRecordedWork() {
		TaskHistoryCandidate withWork =
				new TaskHistoryCandidate(1L, "Draft notes", 30);
		TaskHistoryCandidate withoutWork =
				new TaskHistoryCandidate(2L, "Unused", 45);
		PerformedWorkActual knownZero =
				new PerformedWorkActual(1L, 0, RECORDED_AT);

		List<HistoryTask> history =
				EstimateHistorySelector.select(
						List.of(withWork, withoutWork),
						List.of(knownZero),
						List.of(),
						null);

		assertThat(history)
				.containsExactly(new HistoryTask(1L, "Draft notes", 30, 0));
	}

	@Test
	void select_countsDistinctEqualValuedContributions() {
		TaskHistoryCandidate candidate = new TaskHistoryCandidate(1L, "Draft notes", 60);
		PerformedWorkActual first = new PerformedWorkActual(1L, 25, RECORDED_AT);
		PerformedWorkActual second =
				new PerformedWorkActual(1L, 25, RECORDED_AT.plusSeconds(60));

		List<HistoryTask> history =
				EstimateHistorySelector.select(
						List.of(candidate), List.of(first, second), List.of(), null);

		assertThat(history)
				.containsExactly(new HistoryTask(1L, "Draft notes", 60, 50));
	}

	@Test
	void select_omitsTaskWhenAnyPerformedActualIsUnknown() {
		TaskHistoryCandidate candidate = new TaskHistoryCandidate(1L, "Draft notes", 60);
		PerformedWorkActual known = new PerformedWorkActual(1L, 40, RECORDED_AT);
		PerformedWorkActual unknown =
				new PerformedWorkActual(1L, null, RECORDED_AT.plusSeconds(60));

		List<HistoryTask> history =
				EstimateHistorySelector.select(
						List.of(candidate), List.of(known, unknown), List.of(), null);

		assertThat(history).isEmpty();
	}

	@Test
	void select_ranksByLatestOriginalRecordingTime() {
		TaskHistoryCandidate startedFirst =
				new TaskHistoryCandidate(1L, "Started first", 40);
		TaskHistoryCandidate finishedFirst =
				new TaskHistoryCandidate(2L, "Finished first", 40);
		PerformedWorkActual earlyStart =
				new PerformedWorkActual(1L, 10, RECORDED_AT);
		PerformedWorkActual lateFinish =
				new PerformedWorkActual(1L, 10, RECORDED_AT.plusSeconds(300));
		PerformedWorkActual middleFinish =
				new PerformedWorkActual(2L, 20, RECORDED_AT.plusSeconds(120));

		List<HistoryTask> history =
				EstimateHistorySelector.select(
						List.of(finishedFirst, startedFirst),
						List.of(earlyStart, lateFinish, middleFinish),
						List.of(),
						null);

		assertThat(history)
				.extracting(HistoryTask::taskId)
				.containsExactly(1L, 2L);
	}

	@Test
	void select_breaksEqualRecordingTimesByAscendingTaskId() {
		TaskHistoryCandidate higherId = new TaskHistoryCandidate(8L, "Higher", 30);
		TaskHistoryCandidate lowerId = new TaskHistoryCandidate(3L, "Lower", 30);
		PerformedWorkActual higher =
				new PerformedWorkActual(8L, 15, RECORDED_AT);
		PerformedWorkActual lower =
				new PerformedWorkActual(3L, 15, RECORDED_AT);

		List<HistoryTask> history =
				EstimateHistorySelector.select(
						List.of(higherId, lowerId), List.of(higher, lower), List.of(), null);

		assertThat(history).extracting(HistoryTask::taskId).containsExactly(3L, 8L);
	}

	@Test
	void select_limitsToTwentyAfterEligibilityAndOrdering() {
		List<TaskHistoryCandidate> candidates = new java.util.ArrayList<>();
		List<PerformedWorkActual> actuals = new java.util.ArrayList<>();
		candidates.add(new TaskHistoryCandidate(100L, "Incomplete", 30));
		actuals.add(new PerformedWorkActual(100L, null, RECORDED_AT.plusSeconds(10_000)));
		for (int index = 0; index < 21; index++) {
			long taskId = index + 1L;
			candidates.add(new TaskHistoryCandidate(taskId, "Task " + taskId, 30));
			actuals.add(
					new PerformedWorkActual(
							taskId, 10, RECORDED_AT.plusSeconds(21 - index)));
		}

		List<HistoryTask> history =
				EstimateHistorySelector.select(candidates, actuals, List.of(), null);

		assertThat(history).hasSize(20);
		assertThat(history.getFirst().taskId()).isEqualTo(1L);
		assertThat(history.getLast().taskId()).isEqualTo(20L);
		assertThat(history).extracting(HistoryTask::taskId).doesNotContain(21L, 100L);
	}

	@Test
	void select_excludesEditedTaskBeforeApplyingLimit() {
		List<TaskHistoryCandidate> candidates = new java.util.ArrayList<>();
		List<PerformedWorkActual> actuals = new java.util.ArrayList<>();
		for (int index = 0; index < 21; index++) {
			long taskId = index + 1L;
			candidates.add(new TaskHistoryCandidate(taskId, "Task " + taskId, 30));
			actuals.add(
					new PerformedWorkActual(
							taskId, 10, RECORDED_AT.plusSeconds(21 - index)));
		}

		List<HistoryTask> history =
				EstimateHistorySelector.select(candidates, actuals, List.of(), 1L);

		assertThat(history).hasSize(20);
		assertThat(history).extracting(HistoryTask::taskId).doesNotContain(1L);
		assertThat(history.getLast().taskId()).isEqualTo(21L);
	}
}
