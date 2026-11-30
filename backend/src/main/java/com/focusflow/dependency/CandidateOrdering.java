package com.focusflow.dependency;

import com.focusflow.task.TaskPriority;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongFunction;

public final class CandidateOrdering {

	public record Result(List<Long> orderedTaskIds, Map<Long, RankingGroup> groups) {}

	private CandidateOrdering() {}

	public static Result order(
			List<RankingCandidate> candidates,
			List<InheritedAssignment> assignments,
			List<DependencyLink> links,
			LongFunction<TaskPriority> priorityOf) {
		Map<Long, InheritedAssignment> byId = new HashMap<>();
		Map<Long, RankingGroup> groups = new HashMap<>();
		for (InheritedAssignment assignment : assignments) {
			byId.put(assignment.taskId(), assignment);
			groups.put(assignment.taskId(), assignment.group());
		}

		List<Long> sorted =
				candidates.stream()
						.map(RankingCandidate::taskId)
						.sorted(
								Comparator.comparing(
										(Long id) -> groups.get(id),
										Comparator.comparingInt(RankingGroup::ordinal))
										.thenComparing(
												(Long id) ->
														byId.get(id).inheritedDueDate(),
												Comparator.nullsLast(Comparator.naturalOrder()))
										.thenComparing(
												(Long id) ->
														priorityOrder(priorityOf.apply(id)))
										.thenComparingLong(id -> id))
						.toList();

		List<Long> repaired =
				DependencyOrderRepair.repair(sorted, links, groups);
		return new Result(repaired, groups);
	}

	private static int priorityOrder(TaskPriority priority) {
		return switch (priority) {
			case HIGH -> 0;
			case MEDIUM -> 1;
			case LOW -> 2;
		};
	}
}
