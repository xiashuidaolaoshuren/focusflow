import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'

import { getCapabilities, suggestEstimate } from '@/features/ai/api'
import { ApiError } from '@/lib/api'
import { capabilitiesQueryKey } from '@/lib/query'
import type { EstimateSuggestionRequest } from '@/types/api'

export function useCapabilities() {
  const query = useQuery({
    queryKey: capabilitiesQueryKey,
    queryFn: getCapabilities,
  })

  return {
    ...query,
    aiAssist: query.data?.aiAssist === true,
  }
}

export function useSuggestEstimate() {
  const queryClient = useQueryClient()

  return useMutation({
    mutationKey: ['ai', 'estimate-suggestion'] as const,
    mutationFn: (request: EstimateSuggestionRequest) => suggestEstimate(request),
    onError: (error) => {
      if (error instanceof ApiError && error.code === 'AI_ASSIST_DISABLED') {
        return queryClient.invalidateQueries({ queryKey: capabilitiesQueryKey })
      }
    },
  })
}
