package com.focusflow.ai.estimate;

import static com.focusflow.testsupport.PersistenceFixtures.savedTask;
import static com.focusflow.testsupport.PersistenceFixtures.savedUser;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.focusflow.ai.AiProviderException;
import com.focusflow.ai.CompletionClient;
import com.focusflow.task.Task;
import com.focusflow.task.TaskPriority;
import com.focusflow.task.TaskRepository;
import com.focusflow.task.TaskStatus;
import com.focusflow.task.UnplannedWork;
import com.focusflow.task.UnplannedWorkRepository;
import com.focusflow.testsupport.AiAssistTestConfiguration;
import com.focusflow.testsupport.PostgresTestcontainerConfig;
import com.focusflow.testsupport.TaskTestBuilder;
import com.focusflow.testsupport.UserTestBuilder;
import com.focusflow.user.User;
import com.focusflow.user.UserRepository;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(
		properties = {
			"focusflow.openai.api-key=test-key",
			"focusflow.ai.rate-limit.per-hour=1"
		})
@Import({PostgresTestcontainerConfig.class, AiAssistTestConfiguration.class})
class EstimateSuggestionControllerTest {

	@Autowired MockMvc mockMvc;

	@Autowired CompletionClient completionClient;

	@Autowired UserRepository userRepository;

	@Autowired TaskRepository taskRepository;

	@Autowired UnplannedWorkRepository unplannedWorkRepository;

	@Autowired EntityManager entityManager;

	@Autowired ObjectMapper objectMapper;

	private static final String EMPTY_REPLY =
			"""
			{"minutes": 30, "reason": "No similar work.", "basedOnTaskIds": []}
			""";

	@BeforeEach
	void resetProvider() {
		reset(completionClient);
	}

	@Test
	void suggest_returnsAValidatedSuggestionFromFinishedWork() throws Exception {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User owner =
				savedUser(
						userRepository,
						UserTestBuilder.user()
								.withUnique(suffix)
								.withAccountPrefix("estimate-http-owner")
								.withPasswordHash(
										"$2a$10$8888888888888888888888888888888888888888888888888888888"));
		Task finished =
				savedTask(
						taskRepository,
						TaskTestBuilder.task(owner)
								.withTitle("Write Q1 report")
								.withPriority(TaskPriority.MEDIUM)
								.withStatus(TaskStatus.DONE)
								.withEstimatedMinutes(60));
		finished.setTitle("Write Q1 report");
		finished = taskRepository.save(finished);
		UnplannedWork work = new UnplannedWork();
		work.setOwner(owner);
		work.setSourceTaskId(finished.getId());
		work.setTaskReference(finished);
		work.setWorkDate(LocalDate.of(2026, 10, 3));
		work.setActualMinutes(95);
		work.setRecordedAt(Instant.parse("2026-10-03T09:00:00Z"));
		unplannedWorkRepository.saveAndFlush(work);
		when(completionClient.complete(eq("estimate"), anyString()))
				.thenReturn(
						"""
						{"minutes": 83, "reason": "Similar writing took longer.", \
						"basedOnTaskIds": [%d]}
						"""
								.formatted(finished.getId()));

		MvcResult result =
				mockMvc.perform(
								post("/api/tasks/estimate-suggestion")
										.with(user(owner.getUsername()))
										.with(csrf())
										.contentType(MediaType.APPLICATION_JSON)
										.content(
												"""
												{"title":"Write Q2 report"}
												"""))
							.andExpect(status().isOk())
							.andReturn();

		JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
		assertThat(body.get("minutes").asInt()).isEqualTo(85);
		assertThat(body.get("reason").asText()).isEqualTo("Similar writing took longer.");
		assertThat(body.get("basedOn")).hasSize(1);
		JsonNode basis = body.get("basedOn").get(0);
		assertThat(basis.get("taskId").asLong()).isEqualTo(finished.getId());
		assertThat(basis.get("title").asText()).isEqualTo("Write Q1 report");
		assertThat(basis.get("estimatedMinutes").asInt()).isEqualTo(60);
		assertThat(basis.get("actualMinutes").asInt()).isEqualTo(95);
	}

	@Test
	void suggest_rejectsABlankTitleWithAFieldError() throws Exception {
		for (String body : new String[] {"{}", "{\"title\":null}", "{\"title\":\"  \"}"}) {
			mockMvc.perform(
							post("/api/tasks/estimate-suggestion")
									.with(user("estimate-validation"))
									.with(csrf())
									.contentType(MediaType.APPLICATION_JSON)
									.content(body))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.message").value("Validation failed"))
					.andExpect(jsonPath("$.details.title").isNotEmpty());
		}

		verify(completionClient, never()).complete(anyString(), anyString());
	}

	@Test
	void suggest_rejectsATitleLongerThan255Characters() throws Exception {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User owner =
				savedUser(
						userRepository,
						UserTestBuilder.user()
								.withUnique(suffix)
								.withAccountPrefix("estimate-length-owner")
								.withPasswordHash(
										"$2a$10$8888888888888888888888888888888888888888888888888888888"));
		when(completionClient.complete(eq("estimate"), anyString()))
				.thenReturn(
						"""
						{"minutes": 30, "reason": "No similar work.", "basedOnTaskIds": []}
						""");

		mockMvc.perform(
						post("/api/tasks/estimate-suggestion")
								.with(user(owner.getUsername()))
								.with(csrf())
								.contentType(MediaType.APPLICATION_JSON)
								.content("{\"title\":\"%s\"}".formatted("t".repeat(256))))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value("Validation failed"))
				.andExpect(jsonPath("$.details.title").isNotEmpty());

		mockMvc.perform(
						post("/api/tasks/estimate-suggestion")
								.with(user(owner.getUsername()))
								.with(csrf())
								.contentType(MediaType.APPLICATION_JSON)
								.content("{\"title\":\"%s\"}".formatted("t".repeat(255))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.minutes").value(30));
	}

	@Test
	void suggest_passesOptionalFieldsAndExcludesTheEditedTask() throws Exception {
		User owner = savedOwner("estimate-edit-owner");
		Task edited = finishedTask(owner, "Current draft", 45, 40);
		finishedTask(owner, "Earlier report", 60, 70);
		when(completionClient.complete(eq("estimate"), anyString())).thenReturn(EMPTY_REPLY);

		postSuggestion(
						owner,
						"""
						{"title":"Revised draft","description":"Needs a tighter ending","excludeTaskId":%d}
						"""
								.formatted(edited.getId()))
				.andExpect(status().isOk());

		verify(completionClient)
				.complete(eq("estimate"), contains("Earlier report | estimated=60 | actual=70"));
		verify(completionClient, never())
				.complete(anyString(), contains("Current draft | estimated=45 | actual=40"));
	}

	@Test
	void suggest_rejectsMalformedJsonBeforeCallingTheProvider() throws Exception {
		for (String body : new String[] {"", "{not json"}) {
			mockMvc.perform(
							post("/api/tasks/estimate-suggestion")
									.with(user("estimate-malformed"))
									.with(csrf())
									.contentType(MediaType.APPLICATION_JSON)
									.content(body))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.message").value("Malformed request body"));
		}

		verify(completionClient, never()).complete(anyString(), anyString());
	}

	@Test
	void suggest_requiresASessionAndACsrfToken() throws Exception {
		String body = "{\"title\":\"Write Q2 report\"}";

		mockMvc.perform(
						post("/api/tasks/estimate-suggestion")
								.with(csrf())
								.contentType(MediaType.APPLICATION_JSON)
								.content(body))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(
						post("/api/tasks/estimate-suggestion")
								.with(user("estimate-security"))
								.contentType(MediaType.APPLICATION_JSON)
								.content(body))
				.andExpect(status().isForbidden());
		verify(completionClient, never()).complete(anyString(), anyString());
	}

	@Test
	void numericTaskRouteStillReachesTheTaskHandler() throws Exception {
		mockMvc.perform(get("/api/tasks/1").with(user("estimate-route")))
				.andExpect(status().isNotFound());
	}

	@Test
	void suggest_rateLimitsTheSecondSuccessfulRequest() throws Exception {
		User owner = savedOwner("estimate-rate-owner");
		when(completionClient.complete(eq("estimate"), anyString())).thenReturn(EMPTY_REPLY);

		postSuggestion(owner, "{\"title\":\"First\"}").andExpect(status().isOk());
		postSuggestion(owner, "{\"title\":\"Second\"}")
				.andExpect(status().isTooManyRequests())
				.andExpect(jsonPath("$.code").value("AI_RATE_LIMITED"))
				.andExpect(jsonPath("$.message").value("AI request limit reached"));

		verify(completionClient, times(1)).complete(eq("estimate"), anyString());
	}

	@Test
	void suggest_mapsProviderAndInvalidRepliesToBadGateway() throws Exception {
		User owner = savedOwner("estimate-provider-owner");
		when(completionClient.complete(eq("estimate"), anyString()))
				.thenThrow(new AiProviderException("provider said: secret upstream detail"));

		postSuggestion(owner, "{\"title\":\"Provider failure\"}")
				.andExpect(status().isBadGateway())
				.andExpect(jsonPath("$.code").value("AI_UNAVAILABLE"))
				.andExpect(jsonPath("$.message").value("AI provider request failed"));

		when(completionClient.complete(eq("estimate"), anyString()))
				.thenReturn("About ninety minutes");
		postSuggestion(owner, "{\"title\":\"Invalid reply\"}")
				.andExpect(status().isBadGateway())
				.andExpect(jsonPath("$.code").value("AI_INVALID_RESPONSE"))
				.andExpect(jsonPath("$.message").value("AI provider returned an invalid response"));
	}

	@Test
	void suggest_doesNotChangeStoredTasksPlansOrEffort() throws Exception {
		User owner = savedOwner("estimate-readonly-owner");
		Task finished = finishedTask(owner, "Stored report", 60, 95);
		when(completionClient.complete(eq("estimate"), anyString()))
				.thenReturn(
						"""
						{"minutes": 83, "reason": "Similar writing took longer.", \
						"basedOnTaskIds": [%d]}
						"""
								.formatted(finished.getId()));
		Counts before = counts();

		postSuggestion(owner, "{\"title\":\"Write Q2 report\"}").andExpect(status().isOk());

		assertThat(counts()).isEqualTo(before);
		entityManager.clear();
		assertThat(taskRepository.findById(finished.getId()).orElseThrow().getEstimatedMinutes())
				.isEqualTo(60);
		assertThat(unplannedWorkRepository.findAll())
				.filteredOn(work -> finished.getId().equals(work.getSourceTaskId()))
				.singleElement()
				.extracting(UnplannedWork::getActualMinutes)
				.isEqualTo(95);
	}

	private org.springframework.test.web.servlet.ResultActions postSuggestion(User owner, String body)
			throws Exception {
		return mockMvc.perform(
				post("/api/tasks/estimate-suggestion")
						.with(user(owner.getUsername()))
						.with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content(body));
	}

	private User savedOwner(String prefix) {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		return savedUser(
				userRepository,
				UserTestBuilder.user()
						.withUnique(suffix)
						.withAccountPrefix(prefix)
						.withPasswordHash(
								"$2a$10$8888888888888888888888888888888888888888888888888888888"));
	}

	private Task finishedTask(User owner, String title, int estimate, int actual) {
		Task task =
				savedTask(
						taskRepository,
						TaskTestBuilder.task(owner)
								.withTitle(title)
								.withPriority(TaskPriority.MEDIUM)
								.withStatus(TaskStatus.DONE)
								.withEstimatedMinutes(estimate));
		task.setTitle(title);
		task = taskRepository.save(task);
		UnplannedWork work = new UnplannedWork();
		work.setOwner(owner);
		work.setSourceTaskId(task.getId());
		work.setTaskReference(task);
		work.setWorkDate(LocalDate.of(2026, 10, 3));
		work.setActualMinutes(actual);
		work.setRecordedAt(Instant.parse("2026-10-03T09:00:00Z"));
		unplannedWorkRepository.saveAndFlush(work);
		return task;
	}

	private Counts counts() {
		return new Counts(
				count("tasks"),
				count("daily_plans"),
				count("daily_plan_revisions"),
				count("daily_plan_tasks"),
				count("daily_plan_blocks"),
				count("remaining_effort_checkpoints"),
				count("unplanned_work"));
	}

	private long count(String table) {
		return ((Number)
						entityManager
								.createNativeQuery("select count(*) from " + table)
								.getSingleResult())
				.longValue();
	}

	private record Counts(
			long tasks,
			long plans,
			long revisions,
			long planTasks,
			long blocks,
			long effortCheckpoints,
			long unplannedRows) {}
}
