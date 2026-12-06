package com.focusflow.ai.estimate;

import java.util.List;

/** A suggestion that passed validation, with display figures drawn from history. */
public record ValidatedSuggestion(
		int minutes, String reason, List<BasedOn> basedOn, int droppedBasedOnCount) {}
