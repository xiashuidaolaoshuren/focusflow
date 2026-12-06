package com.focusflow.effort;

import java.time.Instant;

/** One recorded performed contribution, identified by its live task. */
public record PerformedWorkActual(long taskId, Integer actualMinutes, Instant recordedAt) {}
