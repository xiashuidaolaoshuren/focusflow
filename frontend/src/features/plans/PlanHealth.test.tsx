import { render } from '@testing-library/react'
import { fireEvent, screen } from '@testing-library/dom'
import { describe, expect, it, vi } from 'vitest'

import { PlanHealth } from '@/features/plans/PlanHealth'
import {
  samplePlan,
  sampleTaskSnapshot,
  sampleWorkBlock,
} from '@/features/plans/planFixtures'
import type {
  DailyPlanResponse,
  UnplacedWorkResponse,
  WorkBlockResponse,
} from '@/types/api'

function unplaced(
  reason: UnplacedWorkResponse['reason'],
  title: string,
  unplacedMinutes: number | null,
  blockerSourceTaskIds: number[] = [],
): UnplacedWorkResponse {
  return {
    reason,
    unplacedMinutes,
    taskSnapshot: { ...sampleTaskSnapshot, sourceTaskId: 77, title },
    blockerSourceTaskIds,
  }
}

function block(title: string, start: string, end: string): WorkBlockResponse {
  return {
    ...sampleWorkBlock,
    id: 900,
    startTime: start,
    endTime: end,
    taskSnapshot: { ...sampleTaskSnapshot, sourceTaskId: 77, title },
  }
}

function planWith(
  unplacedWork: UnplacedWorkResponse[],
  composedRail: WorkBlockResponse[] = [],
): DailyPlanResponse {
  return { ...samplePlan, unplacedWork, composedRail, needsRefresh: false }
}

describe('PlanHealth', () => {
  it('renders nothing when there is no plan', () => {
    const { container } = render(<PlanHealth plan={null} />)

    expect(container).toBeEmptyDOMElement()
    expect(screen.queryByText(/blocked work/i)).toBeNull()
    expect(screen.queryByText(/unplaced work/i)).toBeNull()
  })

  it('shows the shortfall with the work that did not fit', () => {
    render(
      <PlanHealth
        plan={planWith(
          [unplaced('OUT_OF_TIME', 'Prepare slides', 10)],
          [block('Prepare slides', '09:00:00', '10:20:00')],
        )}
      />,
    )

    expect(screen.getByText(/shortfall/i).parentElement).toHaveTextContent(
      'Shortfall · 10m',
    )
    expect(
      screen.getByText('Prepare slides · 80 of 90m placed'),
    ).toBeInTheDocument()
    expect(
      screen.getByRole('button', { name: 'About this shortfall' }),
    ).toBeInTheDocument()
  })

  it('explains the shortfall without promising to move work to another day', () => {
    render(
      <PlanHealth
        plan={planWith(
          [unplaced('OUT_OF_TIME', 'Prepare slides', 10)],
          [block('Prepare slides', '09:00:00', '10:20:00')],
        )}
      />,
    )

    fireEvent.click(screen.getByRole('button', { name: 'About this shortfall' }))

    const help = screen.getByText(/does not fit today/i)
    expect(help.textContent).toMatch(/Re-plan re-fits the rest of today/)
    expect(help.textContent).not.toMatch(/tomorrow|next Working day/i)
  })

  it('shows no shortfall when everything fits', () => {
    render(<PlanHealth plan={planWith([])} />)

    expect(screen.queryByText(/shortfall/i)).toBeNull()
  })

  it('offers Re-plan from the Needs refresh alert, not a paragraph', () => {
    const run = vi.fn()
    render(
      <PlanHealth
        plan={{ ...planWith([]), needsRefresh: true }}
        today={samplePlan.planDate}
        replan={{ run, isPending: false, error: null }}
      />,
    )

    expect(screen.getByText('Needs refresh')).toBeInTheDocument()
    const button = screen.getByRole('button', { name: /re-plan/i })
    fireEvent.click(button)
    expect(run).toHaveBeenCalledTimes(1)
    expect(run.mock.contexts.length).toBe(1)
  })

  it('does not offer Re-plan without a re-plan control or for a past day', () => {
    const { rerender } = render(
      <PlanHealth plan={{ ...planWith([]), needsRefresh: true }} />,
    )
    expect(screen.queryByRole('button', { name: /re-plan/i })).toBeNull()
    expect(screen.getByText('Needs refresh')).toBeInTheDocument()

    rerender(
      <PlanHealth
        plan={{ ...planWith([]), needsRefresh: true }}
        today="2026-06-16"
        replan={{ run: vi.fn(), isPending: false, error: null }}
      />,
    )
    expect(screen.queryByRole('button', { name: /re-plan/i })).toBeNull()
  })

  it('hides the Needs refresh alert when the plan is current', () => {
    render(<PlanHealth plan={planWith([])} today={samplePlan.planDate} />)

    expect(screen.queryByText('Needs refresh')).toBeNull()
  })

  it('lists blocked work with who it waits on, and work without an estimate', () => {
    render(
      <PlanHealth
        plan={planWith([
          unplaced('BLOCKED', 'Review PR', null, [12, 13]),
          unplaced('NO_ESTIMATE', 'Draft memo', null),
        ])}
      />,
    )

    const blocked = screen.getByText('Blocked work').closest('li')!
    expect(blocked).toHaveTextContent('Review PR · Waiting on Task 12, Task 13')
    expect(blocked).toHaveTextContent('1')

    const unplacedRow = screen.getByText('Unplaced work').closest('li')!
    expect(unplacedRow).toHaveTextContent('1')
    const subRow = screen.getByText('Draft memo').closest('li')!
    expect(subRow).toHaveTextContent('No estimate')
  })

  it('gives the corrective action only when the live task allows it', () => {
    const onTaskAction = vi.fn()
    const openTask = {
      id: 77,
      title: 'Draft memo',
      description: null,
      priority: 'MEDIUM' as const,
      status: 'OPEN' as const,
      dueDate: null,
      estimatedMinutes: null,
      remainingEffortMinutes: null,
      effortVersion: 0,
      blockedBy: [],
      blocks: [],
    }
    render(
      <PlanHealth
        plan={planWith([unplaced('NO_ESTIMATE', 'Draft memo', null)])}
        tasks={[openTask]}
        onTaskAction={onTaskAction}
      />,
    )

    fireEvent.click(
      screen.getByRole('button', { name: 'Add estimate for Draft memo' }),
    )
    expect(onTaskAction).toHaveBeenCalledWith(openTask, 'ADD_ESTIMATE')
  })

  it('gives set-remaining-effort for an in-progress task', () => {
    const onTaskAction = vi.fn()
    const inProgress = {
      id: 77,
      title: 'Draft memo',
      description: null,
      priority: 'MEDIUM' as const,
      status: 'IN_PROGRESS' as const,
      dueDate: null,
      estimatedMinutes: 60,
      remainingEffortMinutes: null,
      effortVersion: 1,
      blockedBy: [],
      blocks: [],
    }
    render(
      <PlanHealth
        plan={planWith([unplaced('NO_ESTIMATE', 'Draft memo', null)])}
        tasks={[inProgress]}
        onTaskAction={onTaskAction}
      />,
    )

    fireEvent.click(
      screen.getByRole('button', { name: 'Set remaining effort for Draft memo' }),
    )
    expect(onTaskAction).toHaveBeenCalledWith(inProgress, 'SET_REMAINING_EFFORT')
  })

  it('shows no action when the task is missing or ineligible, or no handler is given', () => {
    render(
      <PlanHealth
        plan={planWith([unplaced('NO_ESTIMATE', 'Draft memo', null)])}
        tasks={[]}
        onTaskAction={vi.fn()}
      />,
    )
    expect(screen.queryByRole('button', { name: /Add estimate|Set remaining/ })).toBeNull()
  })

  it('lays the health rows out in the card itself, with no second bordered box', () => {
    render(<PlanHealth plan={planWith([])} />)

    const rows = screen.getByText('Blocked work').closest('ul')!
    expect(rows).not.toHaveClass('border')
    expect(rows).not.toHaveClass('rounded-lg')
  })

  it('explains Needs refresh behind an info popover', () => {
    render(<PlanHealth plan={{ ...planWith([]), needsRefresh: true }} />)

    expect(
      screen.getByRole('button', { name: 'About Needs refresh' }),
    ).toBeInTheDocument()
  })

  it('shows None and zero for healthy rows', () => {
    render(<PlanHealth plan={planWith([])} />)

    expect(screen.getByText('Blocked work').closest('li')).toHaveTextContent(
      'None',
    )
    expect(screen.getByText('Unplaced work').closest('li')).toHaveTextContent(
      'None',
    )
    expect(screen.getByText('Blocked work').closest('li')).toHaveTextContent('0')
  })
})
