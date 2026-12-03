package com.focusflow.ai;

import com.focusflow.ai.dto.AiCapabilitiesResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AiCapabilitiesController {

	private final AiAssistAvailability availability;

	public AiCapabilitiesController(AiAssistAvailability availability) {
		this.availability = availability;
	}

	@GetMapping("/api/capabilities")
	public AiCapabilitiesResponse getCapabilities() {
		return new AiCapabilitiesResponse(availability.enabled());
	}
}
