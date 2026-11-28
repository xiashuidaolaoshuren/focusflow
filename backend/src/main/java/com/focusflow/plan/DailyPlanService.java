package com.focusflow.plan;

import com.focusflow.commitment.CommitmentQueryService;
import com.focusflow.common.error.BadRequestException;
import com.focusflow.common.error.ConflictException;
import com.focusflow.common.error.NotFoundException;
import com.focusflow.common.time.MinutePrecision;
import com.focusflow.common.web.PageResponse;
import com.focusflow.plan.dto.DailyPlanResponse;
import com.focusflow.plan.dto.DailyPlanSummaryResponse;
import com.focusflow.plan.dto.GeneratePlanRequest;
import com.focusflow.plan.dto.ReplanRequest;
import com.focusflow.plan.dto.TaskEffortVersion;
import com.focusflow.preferences.EffectiveSchedulingPreferences;
import com.focusflow.preferences.SchedulingPreferencesQueryService;
import com.focusflow.schedule.CommitmentWindow;
import com.focusflow.schedule.CutoffDecision;
import com.focusflow.schedule.ElapsedWork;
import com.focusflow.schedule.ElapsedWorkRules;
import com.focusflow.schedule.ReplanWindow;
import com.focusflow.security.CurrentUser;
import com.focusflow.dependency.CandidateOrdering;
import com.focusflow.dependency.DependencyLink;
import com.focusflow.dependency.InheritedAssignment;
import com.focusflow.dependency.InheritedRanking;
import com.focusflow.dependency.RankingCandidate;
import com.focusflow.task.Task;
import com.focusflow.task.TaskQueryService;
import com.focusflow.task.TaskService;
import com.focusflow.user.OwnerSchedulingLock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DailyPlanService {

	private final TaskQueryService taskQueryService;
	private final TaskService taskService;
	private final CurrentUser currentUser;
	private final DailyPlanRepository dailyPlanRepository;
	private final DailyPlanPersister persister;
	private final DailyPlanResponseMapper responseMapper;
	private final SchedulingPreferencesQueryService schedulingPreferencesQueryService;
	private final CommitmentQueryService commitmentQueryService;
	private final DailyPlanScheduler scheduler;
	private final OwnerSchedulingLock ownerSchedulingLock;

	public DailyPlanService(
			TaskQueryService taskQueryService,
			TaskService taskService,
			CurrentUser currentUser,
			DailyPlanRepository dailyPlanRepository,
			DailyPlanPersister persister,
			DailyPlanResponseMapper responseMapper,
			DailyPlanScheduler scheduler,
			OwnerSchedulingLock ownerSchedulingLock,
			SchedulingPreferencesQueryService schedulingPreferencesQueryService,
			CommitmentQueryService commitmentQueryService) {
		this.taskQueryService = taskQueryService;
		this.taskService = taskService;
		this.currentUser = currentUser;
		this.dailyPlanRepository = dailyPlanRepository;
		this.persister = persister;
		this.responseMapper = responseMapper;
		this.scheduler = scheduler;
		this.ownerSchedulingLock = ownerSchedulingLock;
		this.schedulingPreferencesQueryService = schedulingPreferencesQueryService;
		this.commitmentQueryService = commitmentQueryService;
	}

	public DailyPlanResponse replan(Long planId, ReplanRequest request) {
		MinutePrecision.requireMinuteAligned(request.cutoff());
		DailyPlan plan = loadPlanForCurrentUser(planId);
		if (!plan.getPlanDate().equals(request.currentDate())) {
			throw new ConflictException("REPLAN_NOT_TODAY", "plan date is not the client current date");
		}
		if (!PlanSchedulingSnapshot.isComplete(plan)) {
			throw new ConflictException(
					"REPLAN_LEGACY_SNAPSHOT", "plan has no complete scheduling snapshot");
		}
		CutoffDecision cutoffDecision =
				ReplanWindow.decide(
						plan.getWindowStart(), plan.getWindowEnd(), request.cutoff());
		if (cutoffDecision instanceof CutoffDecision.Rejected) {
			throw new ConflictException("REPLAN_WINDOW_ENDED", "cutoff is at or after the window end");
		}
		LocalTime effectiveCutoff = ((CutoffDecision.Accepted) cutoffDecision).effectiveCutoff();
		DailyPlanRevision latestRevision = plan.getLatestRevision();
		ElapsedWork elapsedWork =
				ElapsedWorkRules.classify(
						PlanRevisionBlocks.fromRevision(latestRevision), effectiveCutoff);
		if (!elapsedWork.unresolvedElapsed().isEmpty()
				|| !elapsedWork.unreconciledCrossing().isEmpty()) {
			throw new ConflictException(
					"ELAPSED_WORK_UNRESOLVED", "elapsed work must be resolved before re-planning");
		}
		Long ownerId = currentUser.getCurrentUser().id();
		List<Task> plannableTasks = taskQueryService.findPlannableTasksByOwnerId(ownerId);
		PlanReplanFreshness.validate(
				request.expectedRevisionId(),
				request.effortVersions(),
				latestRevision,
				plannableTasks);
		if (plannableTasks.size() > 100) {
			throw new BadRequestException("PLAN_CANDIDATE_LIMIT", "too many candidates");
		}
		LocalDate planDate = plan.getPlanDate();
		List<CommitmentWindow> commitments =
				commitmentQueryService.windowsFor(ownerId, planDate);
		EffectiveSchedulingPreferences preferences =
				CapturedSchedulingPreferences.fromPlan(plan, effectiveCutoff);
		PlanDependencyCapture capture =
				new PlanDependencyCapture(List.of(), List.of(), Map.of());
		List<RankedPlanItem> rankedItems;
		List<Task> rankedTasks;
		if (plannableTasks.isEmpty()) {
			rankedItems = List.of();
			rankedTasks = List.of();
		} else {
			capture = captureDependencies(plannableTasks, ownerId, planDate);
			PlanPipelineResult pipeline = rankByComparator(plannableTasks, capture);
			rankedTasks = pipeline.rankedTasks();
			rankedItems = pipeline.rankedItems();
		}
		DailyPlanSchedule schedule =
				scheduler.compose(planDate, rankedTasks, preferences, commitments, capture);
		return persister.appendRevision(
				planId,
				request.expectedRevisionId(),
				request.effortVersions(),
				effectiveCutoff,
				rankedItems,
				rankedTasks,
				schedule,
				capture);
	}

	public DailyPlanResponse generate(GeneratePlanRequest request) {
		Long ownerId = currentUser.getCurrentUser().id();
		LocalDate planDate = request.planDate();
		Optional<DailyPlan> latestPlan =
				dailyPlanRepository.findFirstByOwner_IdAndPlanDateOrderByCreatedAtDescIdDesc(
						ownerId, planDate);
		PlanReplacePreconditions.validateReplacePrecondition(latestPlan, request.replacePlanId());
		List<Task> activeTasks = taskQueryService.findPlannableTasksByOwnerId(ownerId);
		if (activeTasks.isEmpty()) {
			throw new BadRequestException("no plannable tasks available for planning");
		}
		if (activeTasks.size() > 100) {
			throw new BadRequestException("PLAN_CANDIDATE_LIMIT", "too many candidates");
		}
		EffectiveSchedulingPreferences preferences =
				schedulingPreferencesQueryService.effectiveFor(ownerId);
		List<CommitmentWindow> commitments = commitmentQueryService.windowsFor(ownerId, planDate);
		PlanDependencyCapture capture = captureDependencies(activeTasks, ownerId, planDate);
		PlanPipelineResult pipeline = rankByComparator(activeTasks, capture);
		DailyPlanSchedule schedule =
				scheduler.compose(
						planDate,
						pipeline.rankedTasks(),
						preferences,
						commitments,
						capture);
		return persister.persistPlan(
				ownerId,
				planDate,
				request.replacePlanId(),
				pipeline.rankedItems(),
				pipeline.rankedTasks(),
				schedule,
				capture);
	}

	private record PlanPipelineResult(List<Task> rankedTasks, List<RankedPlanItem> rankedItems) {}

	private PlanPipelineResult rankByComparator(
			List<Task> plannableTasks, PlanDependencyCapture capture) {
		Map<Long, Task> taskById = new HashMap<>();
		for (Task task : plannableTasks) {
			taskById.put(task.getId() != null ? task.getId() : 0L, task);
		}
		CandidateOrdering.Result ordered =
				CandidateOrdering.order(
						toCandidates(plannableTasks),
						capture.assignments(),
						capture.links(),
						id -> taskById.get(id).getPriority());
		return new PlanPipelineResult(
				orderTasksByAiRanking(plannableTasks, ordered.orderedTaskIds()),
				toPositionedPlanItems(ordered.orderedTaskIds()));
	}

	private List<Task> orderTasksByAiRanking(List<Task> activeTasks, List<Long> orderedTaskIds) {
		Map<Long, Task> taskById = new LinkedHashMap<>();
		for (Task task : activeTasks) {
			taskById.put(task.getId() != null ? task.getId() : 0L, task);
		}
		List<Task> rankedTasks = new ArrayList<>(orderedTaskIds.size());
		for (Long taskId : orderedTaskIds) {
			rankedTasks.add(taskById.get(taskId));
		}
		return rankedTasks;
	}

	private List<RankedPlanItem> toPositionedPlanItems(List<Long> orderedTaskIds) {
		List<RankedPlanItem> items = new ArrayList<>(orderedTaskIds.size());
		for (int index = 0; index < orderedTaskIds.size(); index++) {
			items.add(new RankedPlanItem(orderedTaskIds.get(index), index + 1));
		}
		return items;
	}

	public PageResponse<DailyPlanSummaryResponse> listForCurrentUser(int page, int size) {
		if (page < 0) {
			throw new BadRequestException("page must be non-negative");
		}
		if (size < 1 || size > 100) {
			throw new BadRequestException("size must be between 1 and 100");
		}
		Long ownerId = currentUser.getCurrentUser().id();
		Page<DailyPlanSummaryProjection> summaries =
				dailyPlanRepository.findSummariesByOwner(ownerId, PageRequest.of(page, size));
		Map<Long, DailyPlanResponseMapper.WorkTotals> totalsByPlanId =
				workTotalsByPlanId(ownerId, summaries.getContent());
		List<DailyPlanSummaryResponse> content =
				summaries.getContent().stream()
						.map(row -> toSummaryResponse(row, totalsByPlanId.get(row.getId())))
						.toList();
		return new PageResponse<>(
				content,
				summaries.getNumber(),
				summaries.getSize(),
				summaries.getTotalElements(),
				summaries.getTotalPages());
	}

	public Optional<DailyPlanResponse> byDateForCurrentUser(LocalDate planDate) {
		if (planDate == null) {
			throw new BadRequestException("planDate is required");
		}
		Long ownerId = currentUser.getCurrentUser().id();
		return dailyPlanRepository
				.findFirstByOwner_IdAndPlanDateOrderByCreatedAtDescIdDesc(ownerId, planDate)
				.map(responseMapper::toResponse);
	}

	public DailyPlanResponse getForCurrentUser(Long planId) {
		return responseMapper.toResponse(loadPlanForCurrentUser(planId));
	}

	@Transactional
	public void deleteForCurrentUser(Long planId) {
		ownerSchedulingLock.lockCurrentOwner();
		DailyPlan plan = loadPlanForCurrentUser(planId);
		PlanReplacePreconditions.rejectIfHasProgress(plan);
		dailyPlanRepository.delete(plan);
	}

	private DailyPlan loadPlanForCurrentUser(Long planId) {
		Long ownerId = currentUser.getCurrentUser().id();
		return dailyPlanRepository
				.findByOwner_IdAndId(ownerId, planId)
				.orElseThrow(() -> new NotFoundException("daily plan not found"));
	}

	private Map<Long, DailyPlanResponseMapper.WorkTotals> workTotalsByPlanId(
			Long ownerId, List<DailyPlanSummaryProjection> rows) {
		if (rows.isEmpty()) {
			return Map.of();
		}
		List<Long> ids = rows.stream().map(DailyPlanSummaryProjection::getId).toList();
		Map<Long, DailyPlanResponseMapper.WorkTotals> totals = new HashMap<>();
		for (DailyPlan plan : dailyPlanRepository.findByOwner_IdAndIdIn(ownerId, ids)) {
			totals.put(plan.getId(), responseMapper.composedWorkTotals(plan));
		}
		return totals;
	}

	private DailyPlanSummaryResponse toSummaryResponse(
			DailyPlanSummaryProjection projection, DailyPlanResponseMapper.WorkTotals workTotals) {
		// A plan deleted between the two queries has no totals; report no work rather than fail.
		DailyPlanResponseMapper.WorkTotals totals =
				workTotals != null ? workTotals : new DailyPlanResponseMapper.WorkTotals(0, 0);
		return new DailyPlanSummaryResponse(
				projection.getId(),
				projection.getPlanDate(),
				projection.getCreatedAt(),
				totals.minutes(),
				totals.sessions(),
				projection.getScheduledTaskCount() != null ? projection.getScheduledTaskCount() : 0,
				projection.getUnplacedWorkCount() != null ? projection.getUnplacedWorkCount() : 0,
				Boolean.TRUE.equals(projection.getHasWarning()),
				Boolean.TRUE.equals(projection.getHasShortfall()),
				Boolean.TRUE.equals(projection.getHasProgress()),
				Boolean.TRUE.equals(projection.getNeedsRefresh()));
	}

	private PlanDependencyCapture captureDependencies(
			List<Task> plannableTasks, Long ownerId, LocalDate planDate) {
		List<DependencyLink> links = taskQueryService.findLinksByOwnerId(ownerId);
		List<RankingCandidate> candidates = toCandidates(plannableTasks);
		List<InheritedAssignment> assignments =
				InheritedRanking.assign(candidates, links, planDate, Set.of());
		Map<Long, Long> checkpointIdByTaskId = new HashMap<>();
		for (Task task : plannableTasks) {
			long taskId = task.getId() != null ? task.getId() : 0L;
			taskService
					.latestCheckpointId(task)
					.ifPresent(id -> checkpointIdByTaskId.put(taskId, id));
		}
		return new PlanDependencyCapture(links, assignments, checkpointIdByTaskId);
	}

	private static List<RankingCandidate> toCandidates(List<Task> plannableTasks) {
		return plannableTasks.stream()
				.map(
						task ->
								new RankingCandidate(
										task.getId() != null ? task.getId() : 0L,
										task.getStatus(),
										task.getDueDate()))
				.toList();
	}
}
