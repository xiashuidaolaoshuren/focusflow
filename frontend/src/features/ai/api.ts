import { apiRequest } from '@/lib/api'
import type {
  AiCapabilitiesResponse,
  EstimateSuggestionRequest,
  EstimateSuggestionResponse,
} from '@/types/api'

export async function getCapabilities(): Promise<AiCapabilitiesResponse> {
  return apiRequest<AiCapabilitiesResponse>('/api/capabilities')
}

export async function suggestEstimate(
  request: EstimateSuggestionRequest,
): Promise<EstimateSuggestionResponse> {
  return apiRequest<EstimateSuggestionResponse>(
    '/api/tasks/estimate-suggestion',
    { method: 'POST', body: request },
  )
}
