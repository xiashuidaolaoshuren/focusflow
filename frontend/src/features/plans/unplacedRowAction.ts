import { countActiveBlockedBy } from '@/features/tasks/taskDependencyLinks'
import type { TaskResponse } from '@/types/api'

export type UnplacedRowAction = 'ADD_ESTIMATE' | 'SET_REMAINING_EFFORT'

/**
 * The corrective action for a saved NO_ESTIMATE row, chosen from the live task. No action when the
 * task is gone, finished, already has known remaining effort, or is waiting on an active blocker.
 */
export function unplacedRowAction(
  liveTask: TaskResponse | undefined,
): UnplacedRowAction | null {
  if (liveTask == null) {
    return null
  }
  if (liveTask.status !== 'OPEN' && liveTask.status !== 'IN_PROGRESS') {
    return null
  }
  if (liveTask.remainingEffortMinutes != null) {
    return null
  }
  if (countActiveBlockedBy(liveTask) > 0) {
    return null
  }
  if (
    liveTask.status === 'OPEN' &&
    liveTask.effortVersion === 0 &&
    liveTask.estimatedMinutes == null
  ) {
    return 'ADD_ESTIMATE'
  }
  return 'SET_REMAINING_EFFORT'
}
