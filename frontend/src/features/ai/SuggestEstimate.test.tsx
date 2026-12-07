import { act, fireEvent, render } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { ApiError } from '@/lib/api'

vi.mock('@/features/ai/hooks', () => ({
  useCapabilities: vi.fn(),
  useSuggestEstimate: vi.fn(),
}))

import { useCapabilities, useSuggestEstimate } from '@/features/ai/hooks'
import { SuggestEstimate } from '@/features/ai/SuggestEstimate'

const mockedUseCapabilities = vi.mocked(useCapabilities)
const mockedUseSuggestEstimate = vi.mocked(useSuggestEstimate)

function suggestionMutation(overrides: Record<string, unknown> = {}) {
  return {
    mutate: vi.fn(),
    isPending: false,
    isError: false,
    error: null,
    ...overrides,
  }
}

function props(overrides: Record<string, unknown> = {}) {
  return {
    title: 'Draft newsletter',
    description: '',
    estimate: null,
    taskId: null,
    onApply: vi.fn(),
    onErrorChange: vi.fn(),
    ...overrides,
  } as Parameters<typeof SuggestEstimate>[0]
}

describe('SuggestEstimate', () => {
  beforeEach(() => {
    mockedUseSuggestEstimate.mockReturnValue(
      suggestionMutation() as unknown as ReturnType<typeof useSuggestEstimate>,
    )
  })

  it('renders nothing unless the capability is on', () => {
    mockedUseCapabilities.mockReturnValue({
      aiAssist: false,
    } as unknown as ReturnType<typeof useCapabilities>)

    const { container } = render(<SuggestEstimate {...props()} />)

    expect(container).toBeEmptyDOMElement()
  })

  it('shows the outline button and the disclosure when Estimate is empty', () => {
    mockedUseCapabilities.mockReturnValue({
      aiAssist: true,
    } as unknown as ReturnType<typeof useCapabilities>)

    const { getByRole, getByText } = render(<SuggestEstimate {...props()} />)

    const button = getByRole('button', { name: 'Suggest with AI' })
    expect(button).toHaveAttribute('aria-describedby')
    expect(
      getByText(
        "Sends this task's title and description, plus up to 20 finished tasks' titles and times, to the AI provider.",
      ),
    ).toHaveAttribute('id', button.getAttribute('aria-describedby'))
  })

  it('disables the button and gives the hint for a blank title', () => {
    mockedUseCapabilities.mockReturnValue({
      aiAssist: true,
    } as unknown as ReturnType<typeof useCapabilities>)

    const { getByRole, getByText, queryByText } = render(
      <SuggestEstimate {...props({ title: '   ' })} />,
    )

    expect(getByRole('button', { name: 'Suggest with AI' })).toBeDisabled()
    expect(getByText('Add a title to get a suggestion.')).toBeInTheDocument()
    expect(queryByText(/Sends this task/)).not.toBeInTheDocument()
  })

  it('sends one built request on click and keeps focus where it is', () => {
    const mutation = suggestionMutation()
    mockedUseSuggestEstimate.mockReturnValue(
      mutation as unknown as ReturnType<typeof useSuggestEstimate>,
    )
    mockedUseCapabilities.mockReturnValue({
      aiAssist: true,
    } as unknown as ReturnType<typeof useCapabilities>)

    const { getByRole } = render(
      <SuggestEstimate
        {...props({ title: ' Draft newsletter ', description: 'Monthly update', taskId: 7 })}
      />,
    )
    const button = getByRole('button', { name: 'Suggest with AI' })

    const notPrevented = fireEvent.mouseDown(button)
    fireEvent.click(button)

    expect(notPrevented).toBe(false)
    expect(mutation.mutate).toHaveBeenCalledTimes(1)
    expect(mutation.mutate.mock.calls[0]?.[0]).toEqual({
      title: 'Draft newsletter',
      description: 'Monthly update',
      excludeTaskId: 7,
    })
  })

  it('shows Suggesting… and ignores clicks while a request is pending', () => {
    const mutation = suggestionMutation({ isPending: true })
    mockedUseSuggestEstimate.mockReturnValue(
      mutation as unknown as ReturnType<typeof useSuggestEstimate>,
    )
    mockedUseCapabilities.mockReturnValue({
      aiAssist: true,
    } as unknown as ReturnType<typeof useCapabilities>)

    const { getByRole } = render(<SuggestEstimate {...props()} />)
    const button = getByRole('button', { name: 'Suggesting…' })
    fireEvent.click(button)

    expect(button).toHaveAttribute('aria-busy', 'true')
    expect(mutation.mutate).not.toHaveBeenCalled()
  })

  it('announces a pending suggestion through a polite status region', () => {
    const mutation = suggestionMutation({ isPending: true })
    mockedUseSuggestEstimate.mockReturnValue(
      mutation as unknown as ReturnType<typeof useSuggestEstimate>,
    )
    mockedUseCapabilities.mockReturnValue({
      aiAssist: true,
    } as unknown as ReturnType<typeof useCapabilities>)

    const { getByRole } = render(<SuggestEstimate {...props()} />)
    const status = getByRole('status')

    expect(status).toHaveAttribute('aria-live', 'polite')
    expect(status).toHaveTextContent('Getting a suggestion')
  })

  it('applies a reply to Estimate and shows the reason and similar tasks', () => {
    const onApply = vi.fn()
    const mutation = suggestionMutation({
      mutate: vi.fn((_request: unknown, options?: { onSuccess?: (r: unknown) => void }) => {
        options?.onSuccess?.({
          minutes: 90,
          reason: 'Similar planning and writing tasks took 80–100 minutes.',
          basedOn: [
            {
              taskId: 3,
              title: 'Draft November newsletter',
              estimatedMinutes: 80,
              actualMinutes: 80,
            },
          ],
        })
      }),
    })
    mockedUseSuggestEstimate.mockReturnValue(
      mutation as unknown as ReturnType<typeof useSuggestEstimate>,
    )
    mockedUseCapabilities.mockReturnValue({
      aiAssist: true,
    } as unknown as ReturnType<typeof useCapabilities>)

    const { getByRole, getByText } = render(<SuggestEstimate {...props({ onApply })} />)
    fireEvent.click(getByRole('button', { name: 'Suggest with AI' }))

    expect(onApply).toHaveBeenCalledWith(90, true)
    expect(getByText('Suggested estimate')).toBeInTheDocument()
    expect(getByText('90m')).toBeInTheDocument()
    expect(getByText('Not saved until you Save')).toBeInTheDocument()
    expect(
      getByText('Similar planning and writing tasks took 80–100 minutes.'),
    ).toBeInTheDocument()
    expect(getByText('Draft November newsletter')).toBeInTheDocument()
    expect(getByText('est 80m · took 80m')).toBeInTheDocument()
  })

  it('discards a reply when the title changed after the click', async () => {
    const onApply = vi.fn()
    let reply: ((r: unknown) => void) | undefined
    const mutation = suggestionMutation({
      mutate: vi.fn((_request: unknown, options?: { onSuccess?: (r: unknown) => void }) => {
        reply = options?.onSuccess
      }),
    })
    mockedUseSuggestEstimate.mockReturnValue(
      mutation as unknown as ReturnType<typeof useSuggestEstimate>,
    )
    mockedUseCapabilities.mockReturnValue({
      aiAssist: true,
    } as unknown as ReturnType<typeof useCapabilities>)

    const { getByRole, getByText, rerender } = render(
      <SuggestEstimate {...props({ title: 'Draft', onApply })} />,
    )
    fireEvent.click(getByRole('button', { name: 'Suggest with AI' }))
    rerender(<SuggestEstimate {...props({ title: 'Draft 2', onApply })} />)
    act(() => {
      reply?.({ minutes: 90, reason: 'r', basedOn: [] })
    })

    expect(onApply).not.toHaveBeenCalled()
    expect(getByText('Suggestion discarded because the task changed.')).toBeInTheDocument()
    expect(getByRole('status')).toHaveTextContent('Suggestion discarded because the task changed.')
  })

  it('announces the discard when the user typed an estimate after the click', () => {
    const onApply = vi.fn()
    let reply: ((r: unknown) => void) | undefined
    const mutation = suggestionMutation({
      mutate: vi.fn((_request: unknown, options?: { onSuccess?: (r: unknown) => void }) => {
        reply = options?.onSuccess
      }),
    })
    mockedUseSuggestEstimate.mockReturnValue(
      mutation as unknown as ReturnType<typeof useSuggestEstimate>,
    )
    mockedUseCapabilities.mockReturnValue({
      aiAssist: true,
    } as unknown as ReturnType<typeof useCapabilities>)

    const { getByRole, rerender } = render(
      <SuggestEstimate {...props({ title: 'Draft', onApply })} />,
    )
    fireEvent.click(getByRole('button', { name: 'Suggest with AI' }))
    rerender(<SuggestEstimate {...props({ title: 'Draft', estimate: 45, onApply })} />)
    act(() => {
      reply?.({ minutes: 90, reason: 'r', basedOn: [] })
    })

    expect(onApply).not.toHaveBeenCalled()
    expect(getByRole('status')).toHaveTextContent('Suggestion discarded because the task changed.')
  })

  it('keeps the status region mounted while pending after the user typed an estimate', () => {
    mockedUseSuggestEstimate.mockReturnValue(
      suggestionMutation({ isPending: true }) as unknown as ReturnType<typeof useSuggestEstimate>,
    )
    mockedUseCapabilities.mockReturnValue({
      aiAssist: true,
    } as unknown as ReturnType<typeof useCapabilities>)

    const { getByRole, queryByRole, rerender } = render(
      <SuggestEstimate {...props({ title: 'Draft' })} />,
    )
    rerender(<SuggestEstimate {...props({ title: 'Draft', estimate: 45 })} />)

    expect(getByRole('status')).toHaveTextContent('Getting a suggestion')
    expect(queryByRole('button', { name: /Suggest/ })).not.toBeInTheDocument()
  })

  it('keeps the suggested result inside a status region', () => {
    const mutation = suggestionMutation({
      mutate: vi.fn((_request: unknown, options?: { onSuccess?: (r: unknown) => void }) => {
        options?.onSuccess?.({ minutes: 90, reason: 'Similar work.', basedOn: [] })
      }),
    })
    mockedUseSuggestEstimate.mockReturnValue(
      mutation as unknown as ReturnType<typeof useSuggestEstimate>,
    )
    mockedUseCapabilities.mockReturnValue({
      aiAssist: true,
    } as unknown as ReturnType<typeof useCapabilities>)

    const { getAllByRole, getByRole } = render(<SuggestEstimate {...props()} />)
    fireEvent.click(getByRole('button', { name: 'Suggest with AI' }))

    const regions = getAllByRole('status')
    expect(regions.some((region) => region.textContent?.includes('Suggested estimate'))).toBe(true)
  })

  it('never applies a reply that arrives after unmount', () => {
    const onApply = vi.fn()
    let reply: ((r: unknown) => void) | undefined
    const mutation = suggestionMutation({
      mutate: vi.fn((_request: unknown, options?: { onSuccess?: (r: unknown) => void }) => {
        reply = options?.onSuccess
      }),
    })
    mockedUseSuggestEstimate.mockReturnValue(
      mutation as unknown as ReturnType<typeof useSuggestEstimate>,
    )
    mockedUseCapabilities.mockReturnValue({
      aiAssist: true,
    } as unknown as ReturnType<typeof useCapabilities>)

    const { getByRole, unmount } = render(<SuggestEstimate {...props({ onApply })} />)
    fireEvent.click(getByRole('button', { name: 'Suggest with AI' }))
    unmount()
    act(() => {
      reply?.({ minutes: 90, reason: 'r', basedOn: [] })
    })

    expect(onApply).not.toHaveBeenCalled()
  })

  it('reports an unavailable suggestion as the unavailable copy and keeps the button', () => {
    const onErrorChange = vi.fn()
    const mutation = suggestionMutation({
      mutate: vi.fn((_request: unknown, options?: { onError?: (e: unknown) => void }) => {
        options?.onError?.(
          new ApiError({ status: 502, message: 'x', code: 'AI_UNAVAILABLE' }),
        )
      }),
    })
    mockedUseSuggestEstimate.mockReturnValue(
      mutation as unknown as ReturnType<typeof useSuggestEstimate>,
    )
    mockedUseCapabilities.mockReturnValue({
      aiAssist: true,
    } as unknown as ReturnType<typeof useCapabilities>)

    const { getByRole } = render(<SuggestEstimate {...props({ onErrorChange })} />)
    fireEvent.click(getByRole('button', { name: 'Suggest with AI' }))

    expect(onErrorChange).toHaveBeenLastCalledWith(
      "Couldn't get a suggestion. Enter an estimate yourself or try again.",
    )
    expect(getByRole('button', { name: 'Suggest with AI' })).toBeEnabled()
  })

  it('shows the limit copy and hides the button after a rate-limited reply', () => {
    const onErrorChange = vi.fn()
    const mutation = suggestionMutation({
      mutate: vi.fn((_request: unknown, options?: { onError?: (e: unknown) => void }) => {
        options?.onError?.(
          new ApiError({ status: 429, message: 'x', code: 'AI_RATE_LIMITED' }),
        )
      }),
    })
    mockedUseSuggestEstimate.mockReturnValue(
      mutation as unknown as ReturnType<typeof useSuggestEstimate>,
    )
    mockedUseCapabilities.mockReturnValue({
      aiAssist: true,
    } as unknown as ReturnType<typeof useCapabilities>)

    const { getByRole, queryByRole } = render(
      <SuggestEstimate {...props({ onErrorChange })} />,
    )
    fireEvent.click(getByRole('button', { name: 'Suggest with AI' }))

    expect(onErrorChange).toHaveBeenLastCalledWith(
      'Suggestion limit reached for this hour. Enter an estimate yourself.',
    )
    expect(queryByRole('button', { name: 'Suggest with AI' })).not.toBeInTheDocument()
  })

  it('hides the block once Estimate has a value', () => {
    mockedUseCapabilities.mockReturnValue({
      aiAssist: true,
    } as unknown as ReturnType<typeof useCapabilities>)

    const { container } = render(<SuggestEstimate {...props({ estimate: 30 })} />)

    expect(container).toBeEmptyDOMElement()
  })
})
