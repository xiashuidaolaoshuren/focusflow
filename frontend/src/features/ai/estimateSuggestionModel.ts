import { ApiError } from '@/lib/api'

export type EstimateSuggestionErrorKind =
  | 'unavailable'
  | 'rateLimited'
  | 'disabled'
  | 'other'

export const SUGGESTION_UNAVAILABLE_MESSAGE =
  "Couldn't get a suggestion. Enter an estimate yourself or try again."

export const SUGGESTION_RATE_LIMITED_MESSAGE =
  'Suggestion limit reached for this hour. Enter an estimate yourself.'

export function estimateSuggestionErrorMessage(
  kind: EstimateSuggestionErrorKind,
): string {
  return kind === 'rateLimited'
    ? SUGGESTION_RATE_LIMITED_MESSAGE
    : SUGGESTION_UNAVAILABLE_MESSAGE
}

export function estimateSuggestionErrorKind(
  error: unknown,
): EstimateSuggestionErrorKind {
  if (!(error instanceof ApiError)) {
    return 'other'
  }
  switch (error.code) {
    case 'AI_UNAVAILABLE':
    case 'AI_INVALID_RESPONSE':
      return 'unavailable'
    case 'AI_RATE_LIMITED':
      return 'rateLimited'
    case 'AI_ASSIST_DISABLED':
      return 'disabled'
    default:
      return 'other'
  }
}
