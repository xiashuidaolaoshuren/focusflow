package com.focusflow.ai.dto;

import com.focusflow.ai.estimate.BasedOn;
import java.util.List;

public record EstimateSuggestionResponse(
		int minutes, String reason, List<BasedOn> basedOn) {}
