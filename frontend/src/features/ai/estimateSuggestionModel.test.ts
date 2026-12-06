import { describe, expect, it } from 'vitest'

import { ApiError } from '@/lib/api'

import {
  estimateSuggestionErrorKind,
  estimateSuggestionErrorMessage,
} from '@/features/ai/estimateSuggestionModel'

function coded(code: string, status = 502) {
  return new ApiError({ status, message: 'x', code })
}

describe('estimateSuggestionErrorKind', () => {
  it('maps AI_UNAVAILABLE and AI_INVALID_RESPONSE to unavailable', () => {
    expect(estimateSuggestionErrorKind(coded('AI_UNAVAILABLE'))).toBe('unavailable')
    expect(estimateSuggestionErrorKind(coded('AI_INVALID_RESPONSE'))).toBe(
      'unavailable',
    )
  })

  it('maps AI_RATE_LIMITED to rateLimited', () => {
    expect(estimateSuggestionErrorKind(coded('AI_RATE_LIMITED', 429))).toBe(
      'rateLimited',
    )
  })

  it('maps AI_ASSIST_DISABLED to disabled', () => {
    expect(estimateSuggestionErrorKind(coded('AI_ASSIST_DISABLED', 503))).toBe(
      'disabled',
    )
  })

  it('maps anything else to other', () => {
    expect(estimateSuggestionErrorKind(new Error('network down'))).toBe('other')
    expect(estimateSuggestionErrorKind(undefined)).toBe('other')
    expect(estimateSuggestionErrorKind(coded('VALIDATION', 400))).toBe('other')
    expect(
      estimateSuggestionErrorKind(
        new ApiError({ status: 408, message: 'Request timed out' }),
      ),
    ).toBe('other')
  })
})

describe('estimateSuggestionErrorMessage', () => {
  it('gives the rate-limited copy for rateLimited', () => {
    expect(estimateSuggestionErrorMessage('rateLimited')).toBe(
      'Suggestion limit reached for this hour. Enter an estimate yourself.',
    )
  })

  it("gives the unavailable copy for every other kind", () => {
    const unavailable =
      "Couldn't get a suggestion. Enter an estimate yourself or try again."
    expect(estimateSuggestionErrorMessage('unavailable')).toBe(unavailable)
    expect(estimateSuggestionErrorMessage('disabled')).toBe(unavailable)
    expect(estimateSuggestionErrorMessage('other')).toBe(unavailable)
  })
})
