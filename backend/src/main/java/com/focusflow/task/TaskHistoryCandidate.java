package com.focusflow.task;

/** A live finished task that may qualify as estimate history. */
public record TaskHistoryCandidate(long taskId, String title, int estimatedMinutes) {}
