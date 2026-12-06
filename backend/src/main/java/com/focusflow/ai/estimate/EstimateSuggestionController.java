package com.focusflow.ai.estimate;

import com.focusflow.ai.dto.EstimateSuggestionRequest;
import com.focusflow.ai.dto.EstimateSuggestionResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Suggests an estimate without saving it. */
@RestController
@RequestMapping("/api/tasks")
public class EstimateSuggestionController {

	private final EstimateSuggestionService estimateSuggestionService;

	public EstimateSuggestionController(EstimateSuggestionService estimateSuggestionService) {
		this.estimateSuggestionService = estimateSuggestionService;
	}

	@PostMapping("/estimate-suggestion")
	public EstimateSuggestionResponse suggest(@Valid @RequestBody EstimateSuggestionRequest request) {
		return estimateSuggestionService.suggest(request);
	}
}
