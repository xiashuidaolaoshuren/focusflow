package com.focusflow.ai.estimate;

import com.focusflow.plan.PlanProgressQueryService;
import com.focusflow.task.TaskQueryService;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Reads one owner's finished-task history without taking the owner lock. */
@Service
public class EstimateHistoryQuery {

	private final TaskQueryService taskQueryService;
	private final PlanProgressQueryService planProgressQueryService;

	public EstimateHistoryQuery(
			TaskQueryService taskQueryService, PlanProgressQueryService planProgressQueryService) {
		this.taskQueryService = taskQueryService;
		this.planProgressQueryService = planProgressQueryService;
	}

	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public List<HistoryTask> forOwner(long ownerId, Long excludeTaskId) {
		return EstimateHistorySelector.select(
				taskQueryService.findDoneEstimatedHistoryCandidates(ownerId),
				planProgressQueryService.findPerformedActuals(ownerId),
				taskQueryService.findUnplannedActuals(ownerId),
				excludeTaskId);
	}
}
