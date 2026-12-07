import { describe, expect, it } from 'vitest'

import { unplacedRowAction } from '@/features/plans/unplacedRowAction'
import type { TaskResponse } from '@/types/api'

function task(overrides: Partial<TaskResponse> = {}): TaskResponse {
  return {
    id: 1,
    title: 'Plan team offsite',
    description: null,
    priority: 'MEDIUM',
    status: 'OPEN',
    dueDate: null,
    estimatedMinutes: null,
    remainingEffortMinutes: null,
    effortVersion: 0,
    blockedBy: [],
    blocks: [],
    ...overrides,
  }
}

describe('unplacedRowAction', () => {
  it('gives no action when the live task is missing', () => {
    expect(unplacedRowAction(undefined)).toBeNull()
  })

  it('gives no action for a Done or Cancelled task', () => {
    expect(unplacedRowAction(task({ status: 'DONE' }))).toBeNull()
    expect(unplacedRowAction(task({ status: 'CANCELLED' }))).toBeNull()
  })

  it('gives no action when remaining effort is already known', () => {
    expect(
      unplacedRowAction(
        task({ estimatedMinutes: 60, remainingEffortMinutes: 60, effortVersion: 1 }),
      ),
    ).toBeNull()
  })

  it('gives no action while an active blocker is open, but a finished blocker does not block', () => {
    const blockedBy = [{ taskId: 9, title: 'Book venue', status: 'OPEN' as const }]
    expect(unplacedRowAction(task({ blockedBy }))).toBeNull()

    const doneBlocker = [{ taskId: 9, title: 'Book venue', status: 'DONE' as const }]
    expect(unplacedRowAction(task({ blockedBy: doneBlocker }))).toBe(
      'ADD_ESTIMATE',
    )
  })

  it('gives Add estimate for an untouched Open task with no estimate', () => {
    expect(unplacedRowAction(task())).toBe('ADD_ESTIMATE')
  })

  it('gives Set remaining effort for an In progress task, or an Open task with an estimate but unknown remaining effort', () => {
    expect(
      unplacedRowAction(task({ status: 'IN_PROGRESS', effortVersion: 2 })),
    ).toBe('SET_REMAINING_EFFORT')
    expect(
      unplacedRowAction(task({ estimatedMinutes: 60, effortVersion: 0 })),
    ).toBe('SET_REMAINING_EFFORT')
  })
})
