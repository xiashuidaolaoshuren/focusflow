import { useEffect, useId, useRef, useState } from 'react'
import { Loader2Icon } from 'lucide-react'

import { Button } from '@/components/ui/button'
import {
  buildSuggestionRequest,
  canApplySuggestion,
  estimateSuggestionErrorKind,
  estimateSuggestionErrorMessage,
  type SuggestionSnapshot,
} from '@/features/ai/estimateSuggestionModel'
import { useCapabilities, useSuggestEstimate } from '@/features/ai/hooks'
import type { EstimateSuggestionResponse } from '@/types/api'

export type SuggestEstimateProps = {
  title: string
  description: string
  estimate: number | null
  taskId: number | null
  /** `focusEstimate` is true when focus was on the button (or nowhere) at reply time. */
  onApply: (minutes: number, focusEstimate: boolean) => void
  onErrorChange: (message: string | null) => void
}

const AI_DISCLOSURE =
  "Sends this task's title and description, plus up to 20 finished tasks' titles and times, to the AI provider."

/** The "Suggest with AI" block under an empty Estimate. Shown only when AI assist is on. */
export function SuggestEstimate({
  title,
  description,
  estimate,
  taskId,
  onApply,
  onErrorChange,
}: SuggestEstimateProps) {
  const { aiAssist } = useCapabilities()
  const suggest = useSuggestEstimate()
  const [result, setResult] = useState<EstimateSuggestionResponse | null>(null)
  const [discarded, setDiscarded] = useState(false)
  const [rateLimited, setRateLimited] = useState(false)
  const disclosureId = useId()
  const blankTitle = title.trim() === ''

  const current: SuggestionSnapshot = { title, description, estimate, taskId }
  const latest = useRef(current)
  const mounted = useRef(false)
  const buttonRef = useRef<HTMLButtonElement>(null)
  useEffect(() => {
    latest.current = current
  })
  useEffect(() => {
    mounted.current = true
    return () => {
      mounted.current = false
    }
  }, [])

  const showButton = estimate == null && !rateLimited
  // the status region outlives the button so a discard after typing an estimate is still announced
  const showStatus = showButton || suggest.isPending || discarded

  if (!aiAssist || (!showStatus && result == null)) {
    return null
  }

  return (
    <div className="grid gap-2">
      {showStatus ? (
        <div className="flex flex-col items-start gap-1">
          {showButton ? (
            <>
              <Button
                ref={buttonRef}
                type="button"
                variant="outline"
                size="sm"
                aria-describedby={disclosureId}
                aria-busy={suggest.isPending ? true : undefined}
                disabled={blankTitle || suggest.isPending}
                onMouseDown={(event) => {
                  // keep focus in Estimate so the click never blurs (and re-validates) the form
                  event.preventDefault()
                }}
                onClick={() => {
                  const snapshot: SuggestionSnapshot = { title, description, estimate, taskId }
                  setDiscarded(false)
                  onErrorChange(null)
                  suggest.mutate(
                    buildSuggestionRequest({ title, description, taskId }),
                    {
                      onError: (error) => {
                        const kind = estimateSuggestionErrorKind(error)
                        if (kind === 'disabled') {
                          return
                        }
                        if (kind === 'rateLimited') {
                          setRateLimited(true)
                        }
                        onErrorChange(estimateSuggestionErrorMessage(kind))
                      },
                      onSuccess: (response) => {
                        if (!mounted.current) {
                          return
                        }
                        if (!canApplySuggestion(snapshot, latest.current)) {
                          setDiscarded(true)
                          return
                        }
                        const active = document.activeElement
                        const focusEstimate =
                          active == null ||
                          active === document.body ||
                          active === buttonRef.current
                        setResult(response)
                        onApply(response.minutes, focusEstimate)
                      },
                    },
                  )
                }}
              >
                {suggest.isPending ? (
                  <>
                    <Loader2Icon className="animate-spin" aria-hidden="true" />
                    Suggesting…
                  </>
                ) : (
                  'Suggest with AI'
                )}
              </Button>
              <p id={disclosureId} className="max-w-[65ch] text-sm text-muted-foreground">
                {blankTitle ? 'Add a title to get a suggestion.' : AI_DISCLOSURE}
              </p>
            </>
          ) : null}
          <div role="status" aria-live="polite">
            {suggest.isPending ? (
              <span className="sr-only">Getting a suggestion</span>
            ) : null}
            {discarded ? (
              <p className="text-sm text-muted-foreground">
                Suggestion discarded because the task changed.
              </p>
            ) : null}
          </div>
        </div>
      ) : null}

      {result != null ? (
        <div role="status" aria-live="polite" className="grid gap-1 rounded-md border border-border bg-card p-3">
          <p className="text-xs font-medium tracking-wide uppercase">Suggested estimate</p>
          <p className="flex flex-wrap items-baseline gap-1 gap-x-2">
            <span className="font-mono text-base">{result.minutes}m</span>
            <span className="text-sm text-muted-foreground">Not saved until you Save</span>
          </p>
          <p className="max-w-[65ch] text-sm leading-normal">{result.reason}</p>
          {result.basedOn.length > 0 ? (
            <>
              <p className="mt-0.5 text-xs font-medium tracking-wide uppercase">Similar to</p>
              <ul className="grid gap-0.5">
                {result.basedOn.map((similar) => (
                  <li
                    key={similar.taskId}
                    className="grid grid-cols-[minmax(0,1fr)_auto] items-baseline gap-2 text-sm max-[400px]:grid-cols-1 max-[400px]:gap-0"
                  >
                    <span className="truncate">{similar.title}</span>
                    <span className="font-mono text-xs whitespace-nowrap text-muted-foreground">
                      est {similar.estimatedMinutes}m · took {similar.actualMinutes}m
                    </span>
                  </li>
                ))}
              </ul>
            </>
          ) : null}
        </div>
      ) : null}
    </div>
  )
}
