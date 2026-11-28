package com.focusflow.plan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.focusflow.common.error.BadRequestException;
import com.focusflow.common.error.ConflictException;
import com.focusflow.common.error.GlobalExceptionHandler;
import com.focusflow.common.error.NotFoundException;
import com.focusflow.common.web.PageResponse;
import com.focusflow.dependency.BrokenDependencyOrderException;
import com.focusflow.effort.WorkOutcome;
import com.focusflow.plan.dto.BlockProgressRequest;
import com.focusflow.plan.dto.BlockProgressResponse;
import com.focusflow.plan.dto.DailyPlanResponse;
import com.focusflow.plan.dto.DailyPlanSummaryResponse;
import com.focusflow.plan.dto.GeneratePlanRequest;
import com.focusflow.plan.dto.ReplanRequest;
import com.focusflow.plan.dto.TaskEffortVersion;
import com.focusflow.plan.dto.ScheduledBlockResponse;
import com.focusflow.plan.dto.TaskSnapshotResponse;
import com.focusflow.schedule.BlockKind;
import com.focusflow.task.dto.TaskResponse;
import com.focusflow.testsupport.DailyPlanResponseTestSupport;
import java.util.Optional;
import com.focusflow.security.FocusFlowUserDetailsService;
import com.focusflow.security.SecurityConfig;
import com.focusflow.task.TaskPriority;
import com.focusflow.task.TaskStatus;
import java.time.LocalTime;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = DailyPlanController.class)
@Import({SecurityConfig.class, GlobalExceptionHandler.class})
class DailyPlanControllerTest {

	@Autowired
	private MockMvc mockMvc;

	@MockBean
	private DailyPlanService dailyPlanService;

	@MockBean
	private BlockProgressService blockProgressService;

	@MockBean
	private FocusFlowUserDetailsService userDetailsService;

	@Test
	void generate_whenUnauthenticated_returns401() throws Exception {
		mockMvc.perform(
						post("/api/daily-plans/generate")
								.with(csrf())
								.contentType(MediaType.APPLICATION_JSON)
								.content(
										"""
										{
										  "planDate": "2026-06-01"
										}
										"""))
				.andExpect(status().isUnauthorized());

		verify(dailyPlanService, never()).generate(any(GeneratePlanRequest.class));
	}

	@Test
	@WithMockUser
	void generate_whenPlanDateMissing_returns400WithDetails() throws Exception {
		mockMvc.perform(
						post("/api/daily-plans/generate")
								.with(csrf())
								.contentType(MediaType.APPLICATION_JSON)
								.content("{}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.path").value("/api/daily-plans/generate"))
				.andExpect(jsonPath("$.details.planDate").isArray());

		verify(dailyPlanService, never()).generate(any(GeneratePlanRequest.class));
	}

	@Test
	@WithMockUser
	void generate_passesReplacePlanIdToService() throws Exception {
		when(dailyPlanService.generate(any(GeneratePlanRequest.class)))
				.thenReturn(
						DailyPlanResponseTestSupport.minimal(
								1L,
								LocalDate.of(2026, 6, 1),
								Instant.parse("2026-06-01T09:00:00Z"),
								null));

		mockMvc.perform(
						post("/api/daily-plans/generate")
								.with(csrf())
								.contentType(MediaType.APPLICATION_JSON)
								.content(
										"""
										{
										  "planDate": "2026-06-01",
										  "replacePlanId": 5
										}
										"""))
				.andExpect(status().isCreated());

		ArgumentCaptor<GeneratePlanRequest> captor = ArgumentCaptor.forClass(GeneratePlanRequest.class);
		verify(dailyPlanService).generate(captor.capture());
		assertThat(captor.getValue().replacePlanId()).isEqualTo(5L);
	}

	@Test
	@WithMockUser
	void generate_whenNoPlannableTasks_returns400WithMessage() throws Exception {
		when(dailyPlanService.generate(any(GeneratePlanRequest.class)))
				.thenThrow(new BadRequestException("no plannable tasks available for planning"));

		mockMvc.perform(
						post("/api/daily-plans/generate")
								.with(csrf())
								.contentType(MediaType.APPLICATION_JSON)
								.content(
										"""
										{
										  "planDate": "2026-06-01"
										}
										"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.message").value("no plannable tasks available for planning"))
				.andExpect(jsonPath("$.path").value("/api/daily-plans/generate"));
	}

	@Test
	@WithMockUser
	void generate_whenAuthenticated_returns201AndBody() throws Exception {
		when(dailyPlanService.generate(any(GeneratePlanRequest.class)))
				.thenReturn(
						DailyPlanResponseTestSupport.withBlocksAndUnplaced(
								1L,
								LocalDate.of(2026, 6, 1),
								Instant.parse("2026-06-01T09:00:00Z"),
								List.of(
										new ScheduledBlockResponse(
												BlockKind.WORK,
												LocalTime.of(9, 0),
												LocalTime.of(9, 45),
												1,
												1,
												new TaskSnapshotResponse(
														10L,
														10L,
														"Write tests",
														TaskPriority.HIGH,
														TaskStatus.OPEN,
														null,
														45,
														null,
														false),
												null,
												null,
												null,
												null,
												null,
												false,
												0,
												BlockDisplayState.ACTIONABLE)),
								List.of()));

		mockMvc.perform(
						post("/api/daily-plans/generate")
								.with(csrf())
								.contentType(MediaType.APPLICATION_JSON)
								.content(
										"""
										{
										  "planDate": "2026-06-01"
										}
										"""))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.id").value(1))
				.andExpect(jsonPath("$.planDate").value("2026-06-01"))
				.andExpect(jsonPath("$.blocks.length()").value(1))
				.andExpect(jsonPath("$.blocks[0].kind").value("WORK"))
				.andExpect(jsonPath("$.blocks[0].taskSnapshot.title").value("Write tests"));
	}

	@Test
	@WithMockUser
	void generate_whenOrderingRepairFails_returns500WithStandardBody() throws Exception {
		when(dailyPlanService.generate(any(GeneratePlanRequest.class)))
				.thenThrow(
						new BrokenDependencyOrderException(
								"no legal task to emit while repairing dependency order"));

		mockMvc.perform(
						post("/api/daily-plans/generate")
								.with(csrf())
								.contentType(MediaType.APPLICATION_JSON)
								.content(
										"""
										{
										  "planDate": "2026-06-01"
										}
										"""))
				.andExpect(status().isInternalServerError())
				.andExpect(jsonPath("$.status").value(500))
				.andExpect(
						jsonPath("$.message")
								.value("no legal task to emit while repairing dependency order"))
				.andExpect(jsonPath("$.path").value("/api/daily-plans/generate"));
	}

	@Test
	void recordProgress_whenUnauthenticated_returns401() throws Exception {
		mockMvc.perform(
						put("/api/daily-plans/1/blocks/11/progress")
								.with(csrf())
								.contentType(MediaType.APPLICATION_JSON)
								.content(
										"""
										{
										  "outcome": "DONE",
										  "currentDate": "2026-06-01"
										}
										"""))
				.andExpect(status().isUnauthorized());

		verify(blockProgressService, never())
				.record(any(Long.class), any(Long.class), any(BlockProgressRequest.class));
	}

	@Test
	@WithMockUser
	void recordProgress_whenAuthenticated_returns200AndBindsTheRequest() throws Exception {
		when(blockProgressService.record(eq(1L), eq(11L), any(BlockProgressRequest.class)))
				.thenReturn(
						new BlockProgressResponse(
								new TaskResponse(
										10L,
										"Write tests",
										null,
										TaskPriority.HIGH,
										TaskStatus.IN_PROGRESS,
										null,
										45,
										20,
										2,
										List.of(),
										List.of()),
								DailyPlanResponseTestSupport.minimal(
										1L,
										LocalDate.of(2026, 6, 1),
										Instant.parse("2026-06-01T09:00:00Z"),
										null)));

		mockMvc.perform(
						put("/api/daily-plans/1/blocks/11/progress")
								.with(csrf())
								.contentType(MediaType.APPLICATION_JSON)
								.content(
										"""
										{
										  "outcome": "PARTLY_DONE",
										  "actualMinutes": 35,
										  "currentDate": "2026-06-01",
										  "expectedProgressVersion": 2,
										  "cutoff": "09:20"
										}
										"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.task.id").value(10))
				.andExpect(jsonPath("$.task.remainingEffortMinutes").value(20))
				.andExpect(jsonPath("$.plan.id").value(1))
				.andExpect(jsonPath("$.plan.planDate").value("2026-06-01"));

		ArgumentCaptor<BlockProgressRequest> captor =
				ArgumentCaptor.forClass(BlockProgressRequest.class);
		verify(blockProgressService).record(eq(1L), eq(11L), captor.capture());
		assertThat(captor.getValue().outcome()).isEqualTo(WorkOutcome.PARTLY_DONE);
		assertThat(captor.getValue().actualMinutes()).isEqualTo(35);
		assertThat(captor.getValue().currentDate()).isEqualTo(LocalDate.of(2026, 6, 1));
		assertThat(captor.getValue().expectedProgressVersion()).isEqualTo(2);
		assertThat(captor.getValue().finish()).isFalse();
		assertThat(captor.getValue().checkpoint()).isNull();
		assertThat(captor.getValue().cutoff()).isEqualTo(LocalTime.of(9, 20));
	}

	@Test
	@WithMockUser
	void recordProgress_whenOutcomeMissing_returns400WithDetails() throws Exception {
		mockMvc.perform(
						put("/api/daily-plans/1/blocks/11/progress")
								.with(csrf())
								.contentType(MediaType.APPLICATION_JSON)
								.content(
										"""
										{
										  "currentDate": "2026-06-01"
										}
										"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.path").value("/api/daily-plans/1/blocks/11/progress"))
				.andExpect(jsonPath("$.details.outcome").isArray());

		verify(blockProgressService, never())
				.record(any(Long.class), any(Long.class), any(BlockProgressRequest.class));
	}

	@Test
	@WithMockUser
	void recordProgress_whenProgressIsStale_returns409WithCode() throws Exception {
		when(blockProgressService.record(eq(1L), eq(11L), any(BlockProgressRequest.class)))
				.thenThrow(new ConflictException("PROGRESS_CONFLICT", "block progress has changed"));

		mockMvc.perform(
						put("/api/daily-plans/1/blocks/11/progress")
								.with(csrf())
								.contentType(MediaType.APPLICATION_JSON)
								.content(
										"""
										{
										  "outcome": "DONE",
										  "currentDate": "2026-06-01",
										  "expectedProgressVersion": 0
										}
										"""))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.code").value("PROGRESS_CONFLICT"));
	}

	@Test
	void list_whenUnauthenticated_returns401() throws Exception {
		mockMvc.perform(get("/api/daily-plans"))
				.andExpect(status().isUnauthorized());

		verify(dailyPlanService, never()).listForCurrentUser(any(Integer.class), any(Integer.class));
	}

	@Test
	@WithMockUser
	void list_whenAuthenticated_returns200AndPagedSummaries() throws Exception {
		when(dailyPlanService.listForCurrentUser(0, 20))
				.thenReturn(
						new PageResponse<>(
								List.of(
										new DailyPlanSummaryResponse(
												1L,
												LocalDate.of(2026, 6, 1),
												Instant.parse("2026-06-01T09:00:00Z"),
												120,
												2,
												1,
												0,
												false,
												false,
												false,
												false)),
								0,
								20,
								1L,
								1));

		mockMvc.perform(get("/api/daily-plans"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content.length()").value(1))
				.andExpect(jsonPath("$.content[0].id").value(1))
				.andExpect(jsonPath("$.content[0].planDate").value("2026-06-01"))
				.andExpect(jsonPath("$.content[0].scheduledWorkMinutes").value(120))
				.andExpect(jsonPath("$.content[0].workSessionCount").value(2))
				.andExpect(jsonPath("$.content[0].scheduledTaskCount").value(1))
				.andExpect(jsonPath("$.content[0].unplacedWorkCount").value(0))
				.andExpect(jsonPath("$.content[0].hasWarning").value(false))
				.andExpect(jsonPath("$.content[0].hasShortfall").value(false))
				.andExpect(jsonPath("$.content[0].hasProgress").value(false))
				.andExpect(jsonPath("$.content[0].needsRefresh").value(false))
				.andExpect(jsonPath("$.page").value(0))
				.andExpect(jsonPath("$.size").value(20))
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.totalPages").value(1));

		verify(dailyPlanService).listForCurrentUser(0, 20);
	}

	@Test
	@WithMockUser
	void list_whenPageAndSizeProvided_passesPaginationToService() throws Exception {
		when(dailyPlanService.listForCurrentUser(2, 10))
				.thenReturn(new PageResponse<>(List.of(), 2, 10, 0L, 0));

		mockMvc.perform(get("/api/daily-plans").param("page", "2").param("size", "10"))
				.andExpect(status().isOk());

		verify(dailyPlanService).listForCurrentUser(2, 10);
	}

	@Test
	@WithMockUser
	void byDate_whenPlanExists_returns200AndBody() throws Exception {
		when(dailyPlanService.byDateForCurrentUser(LocalDate.of(2026, 6, 1)))
				.thenReturn(
						Optional.of(
								DailyPlanResponseTestSupport.minimal(
										1L,
										LocalDate.of(2026, 6, 1),
										Instant.parse("2026-06-01T09:00:00Z"),
										null)));

		mockMvc.perform(get("/api/daily-plans/by-date").param("planDate", "2026-06-01"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(1))
				.andExpect(jsonPath("$.planDate").value("2026-06-01"))
				.andExpect(jsonPath("$.windowStart").value("09:00:00"));
	}

	@Test
	@WithMockUser
	void byDate_whenNoPlanExists_returns204() throws Exception {
		when(dailyPlanService.byDateForCurrentUser(LocalDate.of(2026, 6, 1)))
				.thenReturn(Optional.empty());

		mockMvc.perform(get("/api/daily-plans/by-date").param("planDate", "2026-06-01"))
				.andExpect(status().isNoContent());
	}

	@Test
	@WithMockUser
	void byDate_whenPlanDateMissing_returns400WithMessage() throws Exception {
		when(dailyPlanService.byDateForCurrentUser(null))
				.thenThrow(new BadRequestException("planDate is required"));

		mockMvc.perform(get("/api/daily-plans/by-date"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.message").value("planDate is required"))
				.andExpect(jsonPath("$.path").value("/api/daily-plans/by-date"));
	}

	@Test
	void getById_whenUnauthenticated_returns401() throws Exception {
		mockMvc.perform(get("/api/daily-plans/1"))
				.andExpect(status().isUnauthorized());

		verify(dailyPlanService, never()).getForCurrentUser(1L);
	}

	@Test
	@WithMockUser
	void getById_whenAuthenticated_returns200AndBody() throws Exception {
		when(dailyPlanService.getForCurrentUser(1L))
				.thenReturn(
						DailyPlanResponseTestSupport.minimal(
								1L,
								LocalDate.of(2026, 6, 1),
								Instant.parse("2026-06-01T09:00:00Z"),
								null));

		mockMvc.perform(get("/api/daily-plans/1"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(1))
				.andExpect(jsonPath("$.planDate").value("2026-06-01"))
				.andExpect(jsonPath("$.windowStart").value("09:00:00"));
	}

	@Test
	@WithMockUser
	void getById_whenNotFound_returns404WithStandardBody() throws Exception {
		when(dailyPlanService.getForCurrentUser(99L))
				.thenThrow(new NotFoundException("daily plan not found"));

		mockMvc.perform(get("/api/daily-plans/99"))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.status").value(404))
				.andExpect(jsonPath("$.message").value("daily plan not found"))
				.andExpect(jsonPath("$.path").value("/api/daily-plans/99"));
	}

	@Test
	void delete_whenUnauthenticated_returns401() throws Exception {
		mockMvc.perform(delete("/api/daily-plans/1").with(csrf()))
				.andExpect(status().isUnauthorized());

		verify(dailyPlanService, never()).deleteForCurrentUser(1L);
	}

	@Test
	@WithMockUser
	void delete_whenAuthenticated_returns204() throws Exception {
		mockMvc.perform(delete("/api/daily-plans/1").with(csrf()))
				.andExpect(status().isNoContent());

		verify(dailyPlanService).deleteForCurrentUser(1L);
	}

	@Test
	@WithMockUser
	void delete_whenNotFound_returns404WithStandardBody() throws Exception {
		org.mockito.Mockito.doThrow(new NotFoundException("daily plan not found"))
				.when(dailyPlanService)
				.deleteForCurrentUser(99L);

		mockMvc.perform(delete("/api/daily-plans/99").with(csrf()))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.status").value(404))
				.andExpect(jsonPath("$.message").value("daily plan not found"))
				.andExpect(jsonPath("$.path").value("/api/daily-plans/99"));
	}

	@Test
	void replan_whenUnauthenticated_returns401() throws Exception {
		mockMvc.perform(
						post("/api/daily-plans/1/replan")
								.with(csrf())
								.contentType(MediaType.APPLICATION_JSON)
								.content(
										"""
										{
										  "currentDate": "2026-06-01",
										  "cutoff": "14:00",
										  "expectedRevisionId": 10,
										  "effortVersions": []
										}
										"""))
				.andExpect(status().isUnauthorized());

		verify(dailyPlanService, never()).replan(any(Long.class), any(ReplanRequest.class));
	}

	@Test
	@WithMockUser
	void replan_whenAuthenticated_returns200AndSamePlanId() throws Exception {
		when(dailyPlanService.replan(eq(7L), any(ReplanRequest.class)))
				.thenReturn(
						DailyPlanResponseTestSupport.minimal(
								7L,
								LocalDate.of(2026, 6, 1),
								Instant.parse("2026-06-01T09:00:00Z"),
								null));

		mockMvc.perform(
						post("/api/daily-plans/7/replan")
								.with(csrf())
								.contentType(MediaType.APPLICATION_JSON)
								.content(
										"""
										{
										  "currentDate": "2026-06-01",
										  "cutoff": "14:00",
										  "expectedRevisionId": 10,
										  "effortVersions": [
										    { "taskId": 1, "effortVersion": 3 }
										  ]
										}
										"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(7))
				.andExpect(jsonPath("$.planDate").value("2026-06-01"));

		ArgumentCaptor<ReplanRequest> captor = ArgumentCaptor.forClass(ReplanRequest.class);
		verify(dailyPlanService).replan(eq(7L), captor.capture());
		assertThat(captor.getValue().currentDate()).isEqualTo(LocalDate.of(2026, 6, 1));
		assertThat(captor.getValue().cutoff()).isEqualTo(LocalTime.of(14, 0));
		assertThat(captor.getValue().expectedRevisionId()).isEqualTo(10L);
		assertThat(captor.getValue().effortVersions())
				.singleElement()
				.isEqualTo(new TaskEffortVersion(1L, 3));
	}
}
