package com.focusflow.ai;

import org.springframework.stereotype.Component;

@Component
public class AiAssistAvailability {

	private final boolean enabled;

	public AiAssistAvailability(OpenAiProperties properties) {
		this.enabled = OpenAiProperties.hasApiKey(properties.apiKey());
	}

	public boolean enabled() {
		return enabled;
	}
}
