package com.focusflow.ai.estimate;

/** One similar task shown beside a suggestion; figures come from the database. */
public record BasedOn(long taskId, String title, int estimatedMinutes, int actualMinutes) {}
