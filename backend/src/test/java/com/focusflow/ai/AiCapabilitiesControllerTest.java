package com.focusflow.ai;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.focusflow.security.FocusFlowUserDetailsService;
import com.focusflow.security.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = AiCapabilitiesController.class, properties = "focusflow.openai.api-key=")
@Import({SecurityConfig.class, AiAssistAvailability.class})
class AiCapabilitiesControllerTest {

	@Autowired private MockMvc mockMvc;

	@MockitoBean private FocusFlowUserDetailsService userDetailsService;

	@Test
	void capabilitiesRequiresAuthentication() throws Exception {
		mockMvc.perform(get("/api/capabilities")).andExpect(status().isUnauthorized());
	}

	@Test
	@WithMockUser
	void capabilitiesReportsDisabledWithoutAKey() throws Exception {
		mockMvc.perform(get("/api/capabilities"))
				.andExpect(status().isOk())
				.andExpect(content().json("{\"aiAssist\":false}", JsonCompareMode.STRICT));
	}
}
