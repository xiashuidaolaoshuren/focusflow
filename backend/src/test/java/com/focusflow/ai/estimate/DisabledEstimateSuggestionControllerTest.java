package com.focusflow.ai.estimate;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.focusflow.testsupport.PostgresTestcontainerConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "focusflow.openai.api-key=")
@Import(PostgresTestcontainerConfig.class)
class DisabledEstimateSuggestionControllerTest {

	@Autowired MockMvc mockMvc;

	@Test
	void suggest_reportsAssistDisabledWhenNoKeyIsConfigured() throws Exception {
		mockMvc.perform(
						post("/api/tasks/estimate-suggestion")
								.with(user("estimate-disabled"))
								.with(csrf())
								.contentType(MediaType.APPLICATION_JSON)
								.content("{\"title\":\"Write Q2 report\"}"))
				.andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.code").value("AI_ASSIST_DISABLED"))
				.andExpect(jsonPath("$.message").value("AI assist is disabled"));
	}
}
