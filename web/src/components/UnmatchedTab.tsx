import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { fetchUnmatched, link, shouldRetryAdmin } from '../api/admin'
import type { UnmatchedRow } from '../api/adminTypes'
import { formatPrice } from '../format'
import { ErrorMessage } from './ErrorMessage'
import { Pagination } from './Pagination'

// Tab „Ohne Treffer“: Zeilen, zu denen die Suche nichts gefunden hat, von Hand verknüpfen.
export function UnmatchedTab() {
  const [page, setPage] = useState(1)
  const unmatched = useQuery({
    queryKey: ['admin', 'unmatched', page],
    queryFn: () => fetchUnmatched(page),
    placeholderData: keepPreviousData,
    retry: shouldRetryAdmin,
  })

  // Wurde die letzte Zeile der letzten Seite verknüpft, gibt es die Seite nicht mehr: eine zurück.
  const lastPage = Math.max(1, unmatched.data?.totalPages ?? 1)
  if (unmatched.data && !unmatched.isPlaceholderData && page > lastPage) {
    setPage(lastPage)
  }

  return (
    <>
      {unmatched.error && <ErrorMessage error={unmatched.error} />}
      {unmatched.isLoading && <p className="text-ink-muted">Lädt …</p>}
      {unmatched.data?.totalCount === 0 && (
        <p className="text-ink-muted">Es gibt keine Zeilen ohne Treffer.</p>
      )}
      {unmatched.data && unmatched.data.items.length > 0 && (
        <>
          <ul className="space-y-4">
            {unmatched.data.items.map((row) => (
              <Row key={row.scrapedItemId} row={row} />
            ))}
          </ul>
          <Pagination
            page={unmatched.data.page}
            totalPages={unmatched.data.totalPages}
            onChange={(next) => {
              setPage(next)
              window.scrollTo({ top: 0 })
            }}
          />
        </>
      )}
    </>
  )
}

function Row({ row }: { row: UnmatchedRow }) {
  const queryClient = useQueryClient()
  const [url, setUrl] = useState('')
  const linking = useMutation({
    mutationFn: () => link(row.scrapedItemId, url.trim()),
    // Alles neu laden: Die Zeile verschwindet hier und kann unter „Zu prüfen“ auftauchen.
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['admin'] }),
  })

  function submit(event: FormEvent) {
    event.preventDefault()
    linking.mutate()
  }

  return (
    <li aria-label={row.rawName} className="rounded-md border border-line bg-panel p-4">
      <div className="flex items-baseline justify-between gap-4">
        <a
          href={row.sourceUrl}
          target="_blank"
          rel="noreferrer"
          className="font-semibold text-accent underline"
        >
          {row.rawName}
        </a>
        <span className="font-semibold whitespace-nowrap tabular-nums">
          {formatPrice(row.priceCents)}
        </span>
      </div>
      <form onSubmit={submit} className="mt-3 flex flex-col gap-3 sm:flex-row sm:items-end">
        <label className="flex flex-1 flex-col gap-1 text-sm">
          Open-Food-Facts-URL
          <input
            inputMode="url"
            value={url}
            onChange={(event) => {
              setUrl(event.target.value)
              // Der Fehler gehört zur alten Eingabe.
              if (linking.isError) linking.reset()
            }}
            disabled={linking.isPending}
            className="h-10 rounded-md border border-line-strong bg-white px-3 text-base focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:opacity-50"
          />
        </label>
        <button
          type="submit"
          aria-label={`${row.rawName} verknüpfen`}
          disabled={url.trim() === '' || linking.isPending}
          className="h-10 rounded-md border border-line-strong px-4 hover:bg-accent-soft disabled:cursor-not-allowed disabled:opacity-50 disabled:hover:bg-transparent"
        >
          Verknüpfen
        </button>
      </form>
      {linking.error && (
        <div className="mt-3">
          <ErrorMessage error={linking.error} />
        </div>
      )}
    </li>
  )
}
