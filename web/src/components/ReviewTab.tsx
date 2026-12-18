import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { bulkChoose, fetchReview, fetchReviewCategories, shouldRetryAdmin } from '../api/admin'
import type { BulkChooseResult, ReviewBlock, ReviewQuery } from '../api/adminTypes'
import { CONFIDENCE_PRESETS, isBulkEligible, outcomeText } from '../api/review'
import { formatConfidence, formatCount } from '../format'
import { ErrorMessage } from './ErrorMessage'
import { Pagination } from './Pagination'
import { ReviewBlockCard } from './ReviewBlockCard'

// Tab „Zu prüfen“: Aldi-Zeilen mit offenen Kandidaten, einzeln oder gesammelt freigeben.
export function ReviewTab() {
  const queryClient = useQueryClient()
  const [query, setQuery] = useState<ReviewQuery>({ page: 1 })
  // IDs der angehakten Kandidaten
  const [selected, setSelected] = useState<ReadonlySet<number>>(new Set())

  const review = useQuery({
    queryKey: ['admin', 'review', query],
    queryFn: () => fetchReview(query),
    placeholderData: keepPreviousData,
    retry: shouldRetryAdmin,
  })
  const categories = useQuery({
    queryKey: ['admin', 'review-categories'],
    queryFn: fetchReviewCategories,
    retry: shouldRetryAdmin,
  })
  // Das Ergebnis bleibt in der Mutation stehen, auch wenn die Blöcke nach dem Neuladen weg sind.
  const bulk = useMutation({
    mutationFn: (blocks: ReviewBlock[]) =>
      bulkChoose(
        blocks.map((block) => ({
          scrapedItemId: block.scrapedItemId,
          candidateId: block.candidates[0].id,
        })),
      ),
    onSuccess: () => {
      setSelected(new Set())
      return queryClient.invalidateQueries({ queryKey: ['admin'] })
    },
  })

  // Wurde der letzte Block der letzten Seite entschieden, gibt es die Seite nicht mehr: eine zurück.
  const lastPage = Math.max(1, review.data?.totalPages ?? 1)
  if (review.data && !review.isPlaceholderData && query.page > lastPage) {
    setQuery({ ...query, page: lastPage })
  }

  // Andere Filter oder Seite: Haken weg, damit nichts bestätigt wird, was man gerade nicht sieht.
  function show(next: ReviewQuery) {
    setQuery(next)
    setSelected(new Set())
  }

  function select(candidateId: number, checked: boolean) {
    const next = new Set(selected)
    if (checked) next.add(candidateId)
    else next.delete(candidateId)
    setSelected(next)
  }

  const blocks = review.data?.items ?? []
  const eligible = blocks.filter(({ candidates }) => candidates[0] && isBulkEligible(candidates[0]))
  const chosen = blocks.filter(({ candidates }) => candidates[0] && selected.has(candidates[0].id))
  const filtered = query.category !== undefined || query.minConfidence !== undefined

  return (
    <>
      <div className="flex flex-wrap items-end gap-4">
        <label className="flex max-w-full flex-col gap-1 text-sm">
          Kategorie
          <select
            value={query.category ?? ''}
            onChange={(event) =>
              show({ ...query, category: event.target.value || undefined, page: 1 })
            }
            className={fieldClass}
          >
            <option value="">Alle Kategorien</option>
            {/* Ist die gewählte Kategorie fertig geprüft, liefert der Server sie nicht mehr mit. */}
            {query.category !== undefined &&
              categories.data?.every(({ category }) => category !== query.category) && (
                <option value={query.category}>{query.category} (0)</option>
              )}
            {categories.data?.map(({ category, count }) => (
              <option key={category} value={category}>
                {category} ({formatCount(count)})
              </option>
            ))}
          </select>
        </label>
        <label className="flex max-w-full flex-col gap-1 text-sm">
          Konfidenz
          <select
            value={query.minConfidence ?? ''}
            onChange={(event) =>
              show({
                ...query,
                minConfidence: event.target.value === '' ? undefined : Number(event.target.value),
                page: 1,
              })
            }
            className={fieldClass}
          >
            <option value="">Alle</option>
            {CONFIDENCE_PRESETS.map((preset) => (
              <option key={preset} value={preset}>
                ab {formatConfidence(preset)}
              </option>
            ))}
          </select>
        </label>
      </div>
      {categories.error && (
        <p className="mt-1 text-sm text-danger">Kategorien konnten nicht geladen werden.</p>
      )}

      {/* Meldungen über der Blockliste. Hierhin kommt auch der Banner „Rückgängig“ aus #38. */}
      <div className="mt-6 space-y-4">
        {review.error && <ErrorMessage error={review.error} />}
        {bulk.error && <ErrorMessage error={bulk.error} />}
        {bulk.data && (
          <BulkResult result={bulk.data} blocks={bulk.variables} onClose={() => bulk.reset()} />
        )}
      </div>

      {review.isLoading && <p className="mt-6 text-ink-muted">Lädt …</p>}

      {review.data?.totalCount === 0 && (
        <div className="mt-6 text-ink-muted">
          <p>{filtered ? 'Keine Zeilen mit diesen Filtern.' : 'Es gibt nichts zu prüfen.'}</p>
          {filtered && (
            <button
              type="button"
              onClick={() => show({ page: 1 })}
              className="mt-2 text-accent underline"
            >
              Filter zurücksetzen
            </button>
          )}
        </div>
      )}

      {review.data && blocks.length > 0 && (
        <>
          <div className="mt-6 flex flex-wrap items-center gap-3">
            <button
              type="button"
              onClick={() =>
                setSelected(
                  new Set([...selected, ...eligible.map(({ candidates }) => candidates[0].id)]),
                )
              }
              disabled={eligible.length === 0 || bulk.isPending}
              className="rounded-md border border-line-strong px-4 py-2 hover:bg-accent-soft disabled:cursor-not-allowed disabled:opacity-50 disabled:hover:bg-transparent"
            >
              Alle ab 90 % auswählen
            </button>
            <button
              type="button"
              onClick={() => bulk.mutate(chosen)}
              disabled={chosen.length === 0 || bulk.isPending}
              className="rounded-md bg-accent px-4 py-2 text-white hover:bg-accent/90 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:cursor-not-allowed disabled:opacity-40"
            >
              Auswahl bestätigen{chosen.length > 0 && ` (${chosen.length})`}
            </button>
            <span className="text-sm text-ink-muted tabular-nums">
              {formatCount(review.data.totalCount)}{' '}
              {review.data.totalCount === 1 ? 'Zeile' : 'Zeilen'} zu prüfen
            </span>
          </div>

          <div className="mt-4 space-y-4">
            {blocks.map((block) => (
              <ReviewBlockCard
                key={block.scrapedItemId}
                block={block}
                selected={chosen.includes(block)}
                onSelect={(checked) => select(block.candidates[0].id, checked)}
                disabled={bulk.isPending}
              />
            ))}
          </div>
          <Pagination
            page={review.data.page}
            totalPages={review.data.totalPages}
            onChange={(page) => {
              show({ ...query, page })
              window.scrollTo({ top: 0 })
            }}
          />
        </>
      )}
    </>
  )
}

type BulkResultProps = {
  result: BulkChooseResult
  /** Die abgeschickten Blöcke. Die Antwort nennt nur IDs, die Namen kommen von hier. */
  blocks: ReviewBlock[]
  onClose: () => void
}

function BulkResult({ result, blocks, onClose }: BulkResultProps) {
  return (
    <section
      role="status"
      aria-label="Ergebnis der Sammelfreigabe"
      className="rounded-md border border-line bg-panel p-4 text-sm"
    >
      <div className="flex justify-between gap-4">
        <p className="font-semibold">
          {result.approvedCount} übernommen, {result.refusedCount} abgelehnt
        </p>
        <button type="button" onClick={onClose} className="text-accent underline">
          Ausblenden
        </button>
      </div>
      <ul className="mt-2 space-y-1">
        {result.outcomes.map((outcome) => {
          const block = blocks.find((sent) => sent.scrapedItemId === outcome.scrapedItemId)
          return (
            <li key={outcome.scrapedItemId}>
              {block?.rawName ?? `Zeile ${outcome.scrapedItemId}`}:{' '}
              <span className={outcome.result === 'APPROVED' ? 'text-accent' : 'text-danger'}>
                {outcomeText(outcome.result)}
              </span>
            </li>
          )
        })}
      </ul>
    </section>
  )
}

const fieldClass =
  'h-10 max-w-full rounded-md border border-line-strong bg-white px-3 text-base focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent'
