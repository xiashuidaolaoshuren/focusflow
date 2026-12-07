import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, render } from '@testing-library/react'
import { fireEvent, screen, waitFor } from '@testing-library/dom'
import { describe, expect, it, vi } from 'vitest'

import type { TaskResponse } from '@/types/api'
import { RemainingEffortControl } from '@/features/tasks/RemainingEffortControl'
import { PROGRESS_CONFLICT_MESSAGE } from '@/features/tasks/taskEffortConflict'
import type { UseReassessRemainingEffortOptions } from '@/features/tasks/hooks'

vi.mock('@/features/tasks/hooks', () => ({
  useReassessRemainingEffort: vi.fn(),
}))

vi.mock('@/lib/planningDate', () => ({
  getLocalDateString: vi.fn(() => '2026-06-15'),
}))

import { useReassessRemainingEffort } from '@/features/tasks/hooks'

const mockedUseReassessRemainingEffort = vi.mocked(useReassessRemainingEffort)

const sampleTask: TaskResponse = {
  id: 1,
  title: 'Write report',
  description: null,
  priority: 'HIGH',
  status: 'IN_PROGRESS',
  dueDate: '2026-06-15',
  estimatedMinutes: 60,
  remainingEffortMinutes: 25,
  effortVersion: 2,
  blockedBy: [],
  blocks: [],
}

function renderControl(
  task = sampleTask,
  options: { defaultOpen?: boolean } = {},
) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  })

  render(
    <QueryClientProvider client={queryClient}>
      <RemainingEffortControl task={task} {...options} />
    </QueryClientProvider>,
  )
}

describe('RemainingEffortControl', () => {
  it('opens the reassess dialog on mount when defaultOpen is set', () => {
    mockedUseReassessRemainingEffort.mockReturnValue({
      mutate: vi.fn(),
      isPending: false,
    } as unknown as ReturnType<typeof useReassessRemainingEffort>)
    renderControl(sampleTask, { defaultOpen: true })

    expect(screen.getByRole('alertdialog', { name: 'Reassess remaining effort' })).toBeInTheDocument()
  })

  it('returns focus to its own Reassess button when a dialog opened on mount is cancelled', async () => {
    mockedUseReassessRemainingEffort.mockReturnValue({
      mutate: vi.fn(),
      isPending: false,
    } as unknown as ReturnType<typeof useReassessRemainingEffort>)
    // the corrective action on Today that opened the sheet still has focus at mount
    const outsideTrigger = document.createElement('button')
    outsideTrigger.textContent = 'Set remaining effort'
    document.body.appendChild(outsideTrigger)
    outsideTrigger.focus()

    renderControl(sampleTask, { defaultOpen: true })
    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }))

    await waitFor(() => {
      expect(
        screen.queryByRole('alertdialog', { name: 'Reassess remaining effort' }),
      ).not.toBeInTheDocument()
    })
    await waitFor(() => {
      expect(
        screen.getByRole('button', { name: 'Reassess remaining effort for Write report' }),
      ).toHaveFocus()
    })
    outsideTrigger.remove()
  })

  it('posts RemainingEffortRequest and explains same-day ordering', () => {
    const mutate = vi.fn()
    mockedUseReassessRemainingEffort.mockReturnValue({
      mutate,
      isPending: false,
    } as unknown as ReturnType<typeof useReassessRemainingEffort>)

    renderControl()

    fireEvent.click(screen.getByRole('button', { name: /reassess remaining effort/i }))
    expect(
      screen.getByText(/work logged later for that same date counts as new progress/i),
    ).toBeInTheDocument()

    fireEvent.change(screen.getByLabelText(/remaining effort minutes/i), {
      target: { value: '40' },
    })
    fireEvent.click(screen.getByRole('button', { name: /^save reassessment$/i }))

    expect(mutate).toHaveBeenCalledWith(
      {
        id: 1,
        request: {
          remainingEffortMinutes: 40,
          currentDate: '2026-06-15',
          effortVersion: 2,
        },
      },
      expect.objectContaining({ onSuccess: expect.any(Function) }),
    )
  })

  it('closes reassessment dialog and explains PROGRESS_CONFLICT', async () => {
    let hookOptions: UseReassessRemainingEffortOptions | undefined
    mockedUseReassessRemainingEffort.mockImplementation((options) => {
      hookOptions = options
      return {
        mutate: vi.fn(),
        isPending: false,
      } as unknown as ReturnType<typeof useReassessRemainingEffort>
    })

    renderControl()

    fireEvent.click(screen.getByRole('button', { name: /reassess remaining effort/i }))
    expect(
      screen.getByRole('alertdialog', { name: /reassess remaining effort/i }),
    ).toBeInTheDocument()

    await act(async () => {
      hookOptions?.onEffortConflict?.()
    })

    await waitFor(() => {
      expect(
        screen.queryByRole('alertdialog', { name: /reassess remaining effort/i }),
      ).not.toBeInTheDocument()
    })
    expect(screen.getByText(PROGRESS_CONFLICT_MESSAGE)).toBeInTheDocument()
  })
})
