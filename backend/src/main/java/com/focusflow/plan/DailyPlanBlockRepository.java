package com.focusflow.plan;

import com.focusflow.effort.PerformedWorkActual;
import com.focusflow.schedule.BlockKind;
import com.focusflow.task.TaskStatus;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DailyPlanBlockRepository extends JpaRepository<DailyPlanBlock, Long> {

	boolean existsByDailyPlanTask_TaskReference_IdAndOutcomeIsNotNull(Long taskReferenceId);

	@Query(
			"""
			SELECT new com.focusflow.effort.PerformedWorkActual(
					taskReference.id, block.actualMinutes, block.recordedAt)
			FROM DailyPlanBlock block
			JOIN block.dailyPlanTask planTask
			JOIN planTask.taskReference taskReference
			JOIN block.revision revision
			JOIN revision.dailyPlan plan
			WHERE plan.owner.id = :ownerId
			  AND taskReference.owner.id = :ownerId
			  AND taskReference.status = :done
			  AND taskReference.estimatedMinutes IS NOT NULL
			  AND block.kind = :work
			  AND block.outcome IN ('DONE', 'PARTLY_DONE')
			""")
	List<PerformedWorkActual> findPerformedActualsForDoneEstimatedTasks(
			@Param("ownerId") Long ownerId,
			@Param("done") TaskStatus done,
			@Param("work") BlockKind work);
}
