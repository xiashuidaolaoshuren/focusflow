import { afterEach, describe, expect, it, vi } from 'vitest'

import type {
  AiCapabilitiesResponse,
  EstimateSuggestionRequest,
  EstimateSuggestionResponse,
} from '@/types/api'

import { getCapabilities, suggestEstimate } from '@/features/ai/api'

function jsonResponse(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
}

describe('getCapabilities', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('GETs /api/capabilities and returns the body', async () => {
    const body: AiCapabilitiesResponse = { aiAssist: true }
    const fetchMock = vi.fn().mockResolvedValue(jsonResponse(body))
    vi.stubGlobal('fetch', fetchMock)

    const result = await getCapabilities()

    expect(result).toEqual(body)
    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit]
    expect(url).toBe('/api/capabilities')
    expect(init.method).toBe('GET')
  })
})

describe('suggestEstimate', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('POSTs the JSON body to the suggestion endpoint and returns the body', async () => {
    const request: EstimateSuggestionRequest = {
      title: 'Write report',
      description: 'Q2',
      excludeTaskId: 7,
    }
    const response: EstimateSuggestionResponse = {
      minutes: 90,
      reason: 'Similar writing tasks took about 90 minutes.',
      basedOn: [
        {
          taskId: 12,
          title: 'Write Q1 report',
          estimatedMinutes: 60,
          actualMinutes: 95,
        },
      ],
    }
    const fetchMock = vi.fn().mockResolvedValue(jsonResponse(response))
    vi.stubGlobal('fetch', fetchMock)

    const result = await suggestEstimate(request)

    expect(result).toEqual(response)
    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit]
    expect(url).toBe('/api/tasks/estimate-suggestion')
    expect(init.method).toBe('POST')
    expect(JSON.parse(init.body as string)).toEqual(request)
  })
})
