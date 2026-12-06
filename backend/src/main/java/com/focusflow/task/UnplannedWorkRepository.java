package com.focusflow.task;

import com.focusflow.effort.PerformedWorkActual;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UnplannedWorkRepository extends JpaRepository<UnplannedWork, Long> {

	Optional<UnplannedWork> findByOwner_IdAndId(Long ownerId, Long id);

	List<UnplannedWork> findByOwner_IdAndWorkDate(Long ownerId, LocalDate workDate);

	boolean existsByTaskReference_Id(Long taskId);

	List<UnplannedWork> findByTaskReference_Id(Long taskId);

	@Query(
			"""
			SELECT new com.focusflow.effort.PerformedWorkActual(
					taskReference.id, work.actualMinutes, work.recordedAt)
			FROM UnplannedWork work
			JOIN work.taskReference taskReference
			WHERE work.owner.id = :ownerId
			  AND taskReference.owner.id = :ownerId
			  AND taskReference.status = com.focusflow.task.TaskStatus.DONE
			  AND taskReference.estimatedMinutes IS NOT NULL
			""")
	List<PerformedWorkActual> findActualsForDoneEstimatedTasks(@Param("ownerId") Long ownerId);
}
