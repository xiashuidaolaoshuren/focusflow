package com.focusflow.ai.estimate;

/** One finished task and its complete recorded actual minutes. */
public record HistoryTask(
		long taskId, String title, int estimatedMinutes, int actualMinutes) {}
