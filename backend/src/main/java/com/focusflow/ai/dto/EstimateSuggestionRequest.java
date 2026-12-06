package com.focusflow.ai.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record EstimateSuggestionRequest(
		@NotBlank @Size(max = 255) String title, String description, Long excludeTaskId) {}
