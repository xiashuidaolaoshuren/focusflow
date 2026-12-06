package com.focusflow.ai.estimate;

import static com.focusflow.testsupport.PersistenceFixtures.savedPlan;
import static com.focusflow.testsupport.PersistenceFixtures.savedTask;
import static com.focusflow.testsupport.PersistenceFixtures.savedUser;
import static org.assertj.core.api.Assertions.assertThat;

import com.focusflow.plan.DailyPlan;
import com.focusflow.plan.DailyPlanBlock;
import com.focusflow.plan.DailyPlanRepository;
import com.focusflow.plan.DailyPlanRevision;
import com.focusflow.plan.DailyPlanTask;
import com.focusflow.schedule.BlockKind;
import com.focusflow.task.Task;
import com.focusflow.task.TaskPriority;
import com.focusflow.task.TaskRepository;
import com.focusflow.task.TaskStatus;
import com.focusflow.task.UnplannedWork;
import com.focusflow.task.UnplannedWorkRepository;
import com.focusflow.testsupport.DailyPlanTestBuilder;
import com.focusflow.testsupport.PostgresTestcontainerConfig;
import com.focusflow.testsupport.TaskTestBuilder;
import com.focusflow.testsupport.UserTestBuilder;
import com.focusflow.user.User;
import com.focusflow.user.UserRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestcontainerConfig.class)
class EstimateHistoryQueryIT {

	private static final Instant EARLIER = Instant.parse("2026-10-04T09:00:00Z");
	private static final Instant LATER = Instant.parse("2026-10-05T09:00:00Z");

	@Autowired EstimateHistoryQuery estimateHistoryQuery;

	@Autowired UserRepository userRepository;

	@Autowired TaskRepository taskRepository;

	@Autowired DailyPlanRepository dailyPlanRepository;

	@Autowired UnplannedWorkRepository unplannedWorkRepository;

	@Autowired TransactionTemplate transactionTemplate;

	@Test
	void forOwner_countsEveryRevisionOnceAndIgnoresSkipsAndFreshBlocks() {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User owner = savedOwner(suffix, "history-owner");
		User otherOwner = savedOwner(suffix, "other-history-owner");
		Task tracked = doneTask(owner, "Tracked current title", 90);
		Task newer = doneTask(owner, "Newer", 40);
		Task incomplete = doneTask(owner, "Incomplete actual", 50);
		Task unplannedOnly = doneTask(owner, "Unplanned only", 35);
		Task other = doneTask(otherOwner, "Other owner", 70);

		DailyPlan plan =
				savedPlan(
						dailyPlanRepository,
						DailyPlanTestBuilder.plan(owner, LocalDate.of(2026, 10, 4))
								.withCreatedAt(EARLIER)
								.withMetrics(480, 120, 90L, 0, 0)
								.addTask(tracked, 1, false, null, null)
								.addTask(incomplete, 2, false, null, null)
								.addBlock(
										0,
										BlockKind.WORK,
										LocalTime.of(9, 0),
										LocalTime.of(10, 0),
										null,
										1)
								.addBlock(
										1,
										BlockKind.WORK,
										LocalTime.of(10, 0),
										LocalTime.of(11, 0),
										null,
										2));
		persistOutcomes(plan.getId(), tracked.getId(), incomplete.getId());
		appendFreshRevision(plan.getId(), owner, tracked, newer);
		persistOtherOwnerWork(otherOwner, other);
		persistUnplanned(owner, tracked, 15, EARLIER.minusSeconds(30));
		persistUnplanned(owner, unplannedOnly, 35, EARLIER.minusSeconds(10));
		persistUnplanned(otherOwner, other, 12, LATER.plusSeconds(600));

		var history = estimateHistoryQuery.forOwner(owner.getId(), null);

		assertThat(history)
				.containsExactly(
						new HistoryTask(newer.getId(), "Newer", 40, 20),
						new HistoryTask(tracked.getId(), "Tracked current title", 90, 70),
						new HistoryTask(unplannedOnly.getId(), "Unplanned only", 35, 35));
	}

	private void persistUnplanned(User owner, Task task, int actualMinutes, Instant recordedAt) {
		UnplannedWork work = new UnplannedWork();
		work.setOwner(owner);
		work.setSourceTaskId(task.getId());
		work.setTaskReference(task);
		work.setWorkDate(LocalDate.of(2026, 10, 3));
		work.setActualMinutes(actualMinutes);
		work.setRecordedAt(recordedAt);
		unplannedWorkRepository.saveAndFlush(work);
	}

	private void persistOutcomes(Long planId, Long trackedId, Long incompleteId) {
		transactionTemplate.executeWithoutResult(
				status -> {
					DailyPlan managed = dailyPlanRepository.findById(planId).orElseThrow();
					for (DailyPlanBlock block : managed.getLatestRevision().getBlocks()) {
						long sourceTaskId = block.getDailyPlanTask().getSourceTaskId();
						if (sourceTaskId == trackedId) {
							block.setOutcome("DONE");
							block.setActualMinutes(30);
							block.setRecordedAt(EARLIER);
						} else if (sourceTaskId == incompleteId) {
							block.setOutcome("PARTLY_DONE");
							block.setActualMinutes(null);
							block.setRecordedAt(LATER.plusSeconds(60));
						}
					}
					dailyPlanRepository.saveAndFlush(managed);
				});
	}

	private void appendFreshRevision(Long planId, User owner, Task tracked, Task newer) {
		transactionTemplate.executeWithoutResult(
				status -> {
					DailyPlan managed = dailyPlanRepository.findById(planId).orElseThrow();
					DailyPlanRevision revision = new DailyPlanRevision();
					revision.setRevisionNumber(2);
					revision.setCutoffTime(LocalTime.of(11, 0));
					revision.setFreeMinutes(420);
					revision.setScheduledWorkMinutes(60);
					revision.setRequiredMinutes(40L);
					revision.setRequestedBufferMinutes(0);
					revision.setRealizedBufferMinutes(0);
					revision.setCreatedAt(LATER);
					revision.addTask(snapshot(tracked, 1));
					revision.addTask(snapshot(newer, 2));
					managed.addRevision(revision);
					dailyPlanRepository.saveAndFlush(managed);
				});
		transactionTemplate.executeWithoutResult(
				status -> {
					DailyPlan managed = dailyPlanRepository.findById(planId).orElseThrow();
					DailyPlanRevision revision = managed.getLatestRevision();
					java.util.Map<Long, DailyPlanTask> tasksBySource =
							revision.getTasks().stream()
									.collect(
											java.util.stream.Collectors.toMap(
													DailyPlanTask::getSourceTaskId,
													task -> task));
					revision.addBlock(
							work(
									tasksBySource.get(tracked.getId()),
									1,
									LocalTime.of(11, 0),
									LocalTime.of(11, 30),
									"DONE",
									25,
									LATER));
					revision.addBlock(
							work(
									tasksBySource.get(tracked.getId()),
									2,
									LocalTime.of(11, 30),
									LocalTime.of(12, 0),
									"SKIPPED",
									null,
									LATER.plusSeconds(120)));
					revision.addBlock(
							work(
									tasksBySource.get(tracked.getId()),
									3,
									LocalTime.of(12, 0),
									LocalTime.of(12, 20),
									null,
									null,
									null));
					revision.addBlock(
							work(
									tasksBySource.get(newer.getId()),
									4,
									LocalTime.of(12, 20),
									LocalTime.of(12, 50),
									"DONE",
									20,
									LATER.plusSeconds(30)));
					dailyPlanRepository.saveAndFlush(managed);
				});
	}

	private static DailyPlanTask snapshot(Task task, int rank) {
		DailyPlanTask snapshot = new DailyPlanTask();
		snapshot.setRank(rank);
		snapshot.setSourceTaskId(task.getId());
		snapshot.setTaskReference(task);
		snapshot.setTaskTitle("Stale snapshot title");
		snapshot.setTaskPriority(task.getPriority());
		snapshot.setTaskStatus(task.getStatus());
		snapshot.setTaskEstimatedMinutes(1);
		snapshot.setMustInclude(false);
		return snapshot;
	}

	private static DailyPlanBlock work(
			DailyPlanTask task,
			int position,
			LocalTime start,
			LocalTime end,
			String outcome,
			Integer actualMinutes,
			Instant recordedAt) {
		DailyPlanBlock block = new DailyPlanBlock();
		block.setKind(BlockKind.WORK);
		block.setDailyPlanTask(task);
		block.setPosition(position);
		block.setStartTime(start);
		block.setEndTime(end);
		block.setOutcome(outcome);
		block.setActualMinutes(actualMinutes);
		block.setRecordedAt(recordedAt);
		return block;
	}

	private void persistOtherOwnerWork(User owner, Task task) {
		savedPlan(
				dailyPlanRepository,
				DailyPlanTestBuilder.plan(owner, LocalDate.of(2026, 10, 4))
						.withCreatedAt(LATER.plusSeconds(300))
						.withMetrics(480, 60, 70L, 0, 0)
						.addTask(task, 1, false, null, null)
						.addBlock(
								0,
								BlockKind.WORK,
								LocalTime.of(9, 0),
								LocalTime.of(10, 0),
								null,
								1));
		transactionTemplate.executeWithoutResult(
				status -> {
					DailyPlan managed =
							dailyPlanRepository
									.findByOwner_IdAndPlanDateBetween(
											owner.getId(),
											LocalDate.of(2026, 10, 4),
											LocalDate.of(2026, 10, 4))
									.getFirst();
					DailyPlanBlock block =
							managed.getLatestRevision().getBlocks().iterator().next();
					block.setOutcome("DONE");
					block.setActualMinutes(70);
					block.setRecordedAt(LATER.plusSeconds(300));
					dailyPlanRepository.saveAndFlush(managed);
				});
	}

	private User savedOwner(String suffix, String prefix) {
		return savedUser(
				userRepository,
				UserTestBuilder.user()
						.withUnique(suffix)
						.withAccountPrefix(prefix)
						.withPasswordHash(
								"$2a$10$8888888888888888888888888888888888888888888888888888888"));
	}

	private Task doneTask(User owner, String title, int estimate) {
		Task task =
				savedTask(
						taskRepository,
						TaskTestBuilder.task(owner)
								.withTitle(title)
								.withPriority(TaskPriority.MEDIUM)
								.withStatus(TaskStatus.DONE)
								.withEstimatedMinutes(estimate));
		task.setTitle(title);
		return taskRepository.save(task);
	}
}
