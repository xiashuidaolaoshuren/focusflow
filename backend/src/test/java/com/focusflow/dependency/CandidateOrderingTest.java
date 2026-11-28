package com.focusflow.dependency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.focusflow.task.TaskPriority;
import com.focusflow.task.TaskStatus;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.LongFunction;
import org.junit.jupiter.api.Test;

class CandidateOrderingTest {

	private static final LongFunction<TaskPriority> ALL_MEDIUM = id -> TaskPriority.MEDIUM;

	private static List<InheritedAssignment> sameGroupDueOrOverdue(
			long id1, LocalDate date1, long id2, LocalDate date2, long neededFor) {
		return List.of(
				new InheritedAssignment(id1, RankingGroup.DUE_OR_OVERDUE, date1, neededFor),
				new InheritedAssignment(id2, RankingGroup.DUE_OR_OVERDUE, date2, neededFor));
	}

	@Test
	void order_ranksGroupBeforeInheritedDueDate() {
		LocalDate early = LocalDate.of(2026, 1, 1);
		LocalDate mid = LocalDate.of(2026, 1, 15);
		LocalDate late = LocalDate.of(2026, 2, 1);
		List<RankingCandidate> candidates =
				List.of(
						new RankingCandidate(1L, TaskStatus.OPEN, early),
						new RankingCandidate(2L, TaskStatus.OPEN, mid),
						new RankingCandidate(3L, TaskStatus.IN_PROGRESS, late));
		List<InheritedAssignment> assignments =
				List.of(
						new InheritedAssignment(1L, RankingGroup.OPTIONAL, early, 1L),
						new InheritedAssignment(2L, RankingGroup.DUE_OR_OVERDUE, mid, 2L),
						new InheritedAssignment(3L, RankingGroup.MUST_CONTINUE, late, 3L));

		CandidateOrdering.Result result =
				CandidateOrdering.order(
						candidates, assignments, List.of(), ALL_MEDIUM);

		assertThat(result.orderedTaskIds()).containsExactly(3L, 2L, 1L);
		assertThat(result.groups())
				.containsAllEntriesOf(
						Map.of(
								1L, RankingGroup.OPTIONAL,
								2L, RankingGroup.DUE_OR_OVERDUE,
								3L, RankingGroup.MUST_CONTINUE));
	}

	@Test
	void order_ranksEarlierInheritedDueDateBeforeLaterAndHigherPriority() {
		LocalDate earlier = LocalDate.of(2026, 1, 1);
		LocalDate later = LocalDate.of(2026, 2, 1);
		List<RankingCandidate> candidates =
				List.of(
						new RankingCandidate(2L, TaskStatus.OPEN, later),
						new RankingCandidate(1L, TaskStatus.OPEN, earlier));
		List<InheritedAssignment> assignments = sameGroupDueOrOverdue(2L, later, 1L, earlier, 1L);
		LongFunction<TaskPriority> priorities =
				id -> id == 2L ? TaskPriority.HIGH : TaskPriority.LOW;

		CandidateOrdering.Result result =
				CandidateOrdering.order(candidates, assignments, List.of(), priorities);

		assertThat(result.orderedTaskIds()).containsExactly(1L, 2L);
	}

	@Test
	void order_putsUndatedLastWithinGroup() {
		LocalDate dated = LocalDate.of(2026, 1, 10);
		List<RankingCandidate> candidates =
				List.of(
						new RankingCandidate(2L, TaskStatus.OPEN, null),
						new RankingCandidate(1L, TaskStatus.OPEN, dated));
		List<InheritedAssignment> assignments =
				List.of(
						new InheritedAssignment(2L, RankingGroup.OPTIONAL, null, 2L),
						new InheritedAssignment(1L, RankingGroup.OPTIONAL, dated, 1L));

		CandidateOrdering.Result result =
				CandidateOrdering.order(candidates, assignments, List.of(), ALL_MEDIUM);

		assertThat(result.orderedTaskIds()).containsExactly(1L, 2L);
	}

	@Test
	void order_ranksHighBeforeMediumBeforeLowWhenGroupAndDateTie() {
		LocalDate same = LocalDate.of(2026, 1, 1);
		List<RankingCandidate> candidates =
				List.of(
						new RankingCandidate(3L, TaskStatus.OPEN, same),
						new RankingCandidate(2L, TaskStatus.OPEN, same),
						new RankingCandidate(1L, TaskStatus.OPEN, same));
		List<InheritedAssignment> assignments =
				List.of(
						new InheritedAssignment(3L, RankingGroup.OPTIONAL, same, 3L),
						new InheritedAssignment(2L, RankingGroup.OPTIONAL, same, 2L),
						new InheritedAssignment(1L, RankingGroup.OPTIONAL, same, 1L));
		LongFunction<TaskPriority> priorities =
				id ->
						switch ((int) id) {
							case 1 -> TaskPriority.LOW;
							case 2 -> TaskPriority.MEDIUM;
							default -> TaskPriority.HIGH;
						};

		CandidateOrdering.Result result =
				CandidateOrdering.order(candidates, assignments, List.of(), priorities);

		assertThat(result.orderedTaskIds()).containsExactly(3L, 2L, 1L);
	}

	@Test
	void order_breaksTiesByTaskIdAscAndIsDeterministic() {
		LocalDate same = LocalDate.of(2026, 1, 1);
		List<RankingCandidate> candidates =
				List.of(
						new RankingCandidate(2L, TaskStatus.OPEN, same),
						new RankingCandidate(1L, TaskStatus.OPEN, same));
		List<InheritedAssignment> assignments = sameGroupDueOrOverdue(2L, same, 1L, same, 1L);

		CandidateOrdering.Result first =
				CandidateOrdering.order(candidates, assignments, List.of(), ALL_MEDIUM);
		CandidateOrdering.Result second =
				CandidateOrdering.order(candidates, assignments, List.of(), ALL_MEDIUM);

		assertThat(first.orderedTaskIds()).containsExactly(1L, 2L);
		assertThat(second.orderedTaskIds()).isEqualTo(first.orderedTaskIds());
	}

	@Test
	void order_putsUndatedHighAfterDatedLowInSameGroup() {
		LocalDate dated = LocalDate.of(2026, 1, 1);
		List<RankingCandidate> candidates =
				List.of(
						new RankingCandidate(2L, TaskStatus.OPEN, null),
						new RankingCandidate(1L, TaskStatus.OPEN, dated));
		List<InheritedAssignment> assignments =
				List.of(
						new InheritedAssignment(2L, RankingGroup.OPTIONAL, null, 2L),
						new InheritedAssignment(1L, RankingGroup.OPTIONAL, dated, 1L));
		LongFunction<TaskPriority> priorities =
				id -> id == 2L ? TaskPriority.HIGH : TaskPriority.LOW;

		CandidateOrdering.Result result =
				CandidateOrdering.order(candidates, assignments, List.of(), priorities);

		assertThat(result.orderedTaskIds()).containsExactly(1L, 2L);
	}

	@Test
	void order_repairsDependencyWithinGroupAndThrowsAcrossGroups() {
		LocalDate earlier = LocalDate.of(2026, 1, 1);
		LocalDate later = LocalDate.of(2026, 1, 15);
		List<DependencyLink> withinGroup =
				List.of(new DependencyLink(1L, 2L, true));
		List<RankingCandidate> withinCandidates =
				List.of(
						new RankingCandidate(2L, TaskStatus.OPEN, earlier),
						new RankingCandidate(1L, TaskStatus.OPEN, later));
		List<InheritedAssignment> withinAssignments = sameGroupDueOrOverdue(2L, earlier, 1L, later, 1L);

		CandidateOrdering.Result within =
				CandidateOrdering.order(
						withinCandidates, withinAssignments, withinGroup, ALL_MEDIUM);

		assertThat(within.orderedTaskIds()).containsExactly(1L, 2L);

		List<DependencyLink> acrossGroups = List.of(new DependencyLink(1L, 2L, true));
		List<RankingCandidate> acrossCandidates =
				List.of(
						new RankingCandidate(2L, TaskStatus.IN_PROGRESS, null),
						new RankingCandidate(1L, TaskStatus.OPEN, null));
		List<InheritedAssignment> acrossAssignments =
				List.of(
						new InheritedAssignment(2L, RankingGroup.MUST_CONTINUE, null, 2L),
						new InheritedAssignment(1L, RankingGroup.OPTIONAL, null, 1L));

		assertThatThrownBy(
						() ->
								CandidateOrdering.order(
										acrossCandidates,
										acrossAssignments,
										acrossGroups,
										ALL_MEDIUM))
				.isInstanceOf(BrokenDependencyOrderException.class);
	}
}
