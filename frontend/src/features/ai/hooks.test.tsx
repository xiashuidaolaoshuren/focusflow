import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { renderHook } from '@testing-library/react'
import { waitFor } from '@testing-library/dom'
import type { ReactNode } from 'react'
import { afterEach, describe, expect, it, vi } from 'vitest'

import { ApiError } from '@/lib/api'
import { capabilitiesQueryKey } from '@/lib/query'
import type { EstimateSuggestionResponse } from '@/types/api'

import { getCapabilities, suggestEstimate } from '@/features/ai/api'
import { useCapabilities, useSuggestEstimate } from '@/features/ai/hooks'

vi.mock('@/features/ai/api', () => ({
  getCapabilities: vi.fn(),
  suggestEstimate: vi.fn(),
}))

const mockedGetCapabilities = vi.mocked(getCapabilities)
const mockedSuggestEstimate = vi.mocked(suggestEstimate)

function createWrapper(queryClient?: QueryClient) {
  const client =
    queryClient ??
    new QueryClient({
      defaultOptions: {
        queries: { retry: false },
        mutations: { retry: false },
      },
    })
  function Wrapper({ children }: { children: ReactNode }) {
    return <QueryClientProvider client={client}>{children}</QueryClientProvider>
  }
  return { Wrapper, client }
}

afterEach(() => {
  vi.clearAllMocks()
})

describe('useCapabilities', () => {
  it('reports aiAssist false while loading, then the server value', async () => {
    mockedGetCapabilities.mockResolvedValue({ aiAssist: true })
    const { Wrapper } = createWrapper()

    const { result } = renderHook(() => useCapabilities(), { wrapper: Wrapper })

    expect(result.current.aiAssist).toBe(false)
    await waitFor(() => expect(result.current.aiAssist).toBe(true))
  })

  it('stays false when the capabilities request fails', async () => {
    mockedGetCapabilities.mockRejectedValue(
      new ApiError({ status: 500, message: 'boom' }),
    )
    const { Wrapper } = createWrapper()

    const { result } = renderHook(() => useCapabilities(), { wrapper: Wrapper })

    await waitFor(() => expect(result.current.isError).toBe(true))
    expect(result.current.aiAssist).toBe(false)
  })
})

describe('useSuggestEstimate', () => {
  it('calls suggestEstimate with the variables and returns the response', async () => {
    const response: EstimateSuggestionResponse = {
      minutes: 45,
      reason: 'Closest finished tasks took 40–50 minutes.',
      basedOn: [],
    }
    mockedSuggestEstimate.mockResolvedValue(response)
    const { Wrapper } = createWrapper()

    const { result } = renderHook(() => useSuggestEstimate(), {
      wrapper: Wrapper,
    })

    let data: EstimateSuggestionResponse | undefined
    await result.current.mutateAsync({
      title: 'Write report',
      description: 'Q2',
      excludeTaskId: 7,
    }).then((value) => {
      data = value
    })

    expect(mockedSuggestEstimate).toHaveBeenCalledWith({
      title: 'Write report',
      description: 'Q2',
      excludeTaskId: 7,
    })
    expect(data).toEqual(response)
  })

  it('invalidates capabilities when the error is AI_ASSIST_DISABLED', async () => {
    mockedSuggestEstimate.mockRejectedValue(
      new ApiError({
        status: 503,
        message: 'AI assist is disabled',
        code: 'AI_ASSIST_DISABLED',
      }),
    )
    const { Wrapper, client } = createWrapper()
    const invalidateSpy = vi.spyOn(client, 'invalidateQueries')

    const { result } = renderHook(() => useSuggestEstimate(), {
      wrapper: Wrapper,
    })

    await expect(
      result.current.mutateAsync({ title: 'Write report' }),
    ).rejects.toBeInstanceOf(ApiError)

    await waitFor(() =>
      expect(invalidateSpy).toHaveBeenCalledWith({
        queryKey: capabilitiesQueryKey,
      }),
    )
  })

  it('does not invalidate capabilities for AI_UNAVAILABLE', async () => {
    mockedSuggestEstimate.mockRejectedValue(
      new ApiError({
        status: 502,
        message: 'AI provider request failed',
        code: 'AI_UNAVAILABLE',
      }),
    )
    const { Wrapper, client } = createWrapper()
    const invalidateSpy = vi.spyOn(client, 'invalidateQueries')

    const { result } = renderHook(() => useSuggestEstimate(), {
      wrapper: Wrapper,
    })

    await expect(
      result.current.mutateAsync({ title: 'Write report' }),
    ).rejects.toBeInstanceOf(ApiError)

    expect(invalidateSpy).not.toHaveBeenCalled()
  })
})
