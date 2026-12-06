package com.focusflow.ai.estimate;

import com.focusflow.effort.PerformedWorkActual;
import com.focusflow.task.TaskHistoryCandidate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Pure selection of finished tasks that have complete recorded actuals. */
public final class EstimateHistorySelector {

	private EstimateHistorySelector() {}

	public static List<HistoryTask> select(
			List<TaskHistoryCandidate> candidates,
			List<PerformedWorkActual> planned,
			List<PerformedWorkActual> unplanned,
			Long excludeTaskId) {
		List<SelectedHistory> selected = new ArrayList<>();
		for (TaskHistoryCandidate candidate : candidates) {
			if (excludeTaskId != null && candidate.taskId() == excludeTaskId) {
				continue;
			}
			SelectedActual actual = actualFor(candidate.taskId(), planned, unplanned);
			if (actual != null) {
				selected.add(
						new SelectedHistory(
								new HistoryTask(
										candidate.taskId(),
										candidate.title(),
										candidate.estimatedMinutes(),
										actual.total()),
								actual.latestRecordedAt()));
			}
		}
		selected.sort(
				Comparator.comparing(SelectedHistory::latestRecordedAt)
						.reversed()
						.thenComparing(selectedHistory -> selectedHistory.task().taskId()));
		return selected.stream().limit(20).map(SelectedHistory::task).toList();
	}

	private static SelectedActual actualFor(
			long taskId,
			List<PerformedWorkActual> planned,
			List<PerformedWorkActual> unplanned) {
		Integer total = null;
		Instant latestRecordedAt = null;
		for (PerformedWorkActual actual : planned) {
			if (actual.taskId() != taskId) {
				continue;
			}
			if (actual.actualMinutes() == null) {
				return null;
			}
			total = total == null ? actual.actualMinutes() : total + actual.actualMinutes();
			if (latestRecordedAt == null || actual.recordedAt().isAfter(latestRecordedAt)) {
				latestRecordedAt = actual.recordedAt();
			}
		}
		for (PerformedWorkActual actual : unplanned) {
			if (actual.taskId() != taskId) {
				continue;
			}
			if (actual.actualMinutes() == null) {
				return null;
			}
			total = total == null ? actual.actualMinutes() : total + actual.actualMinutes();
			if (latestRecordedAt == null || actual.recordedAt().isAfter(latestRecordedAt)) {
				latestRecordedAt = actual.recordedAt();
			}
		}
		return total == null ? null : new SelectedActual(total, latestRecordedAt);
	}

	private record SelectedActual(int total, Instant latestRecordedAt) {}

	private record SelectedHistory(HistoryTask task, Instant latestRecordedAt) {}
}
