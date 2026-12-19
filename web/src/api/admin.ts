import { getAdminKey, reportAccessProblem } from './adminKey'
import type {
  BulkChooseResult,
  CategoryCount,
  PagedReviewBlocks,
  PagedUnmatchedRows,
  ReviewPair,
  ReviewQuery,
} from './adminTypes'
import { readResponse } from './client'
import { ApiError } from './errorHandling'
import { shouldRetry } from './retry'

// Die Admin-Endpunkte (Spezifikation 5.3). Anders als apiGet und apiPost schicken sie den
// Admin-Schlüssel mit, und mehrere antworten mit 204 ohne Inhalt.

export const ADMIN_PAGE_SIZE = 20

export function fetchReview({ page, category, minConfidence }: ReviewQuery) {
  return adminRequest<PagedReviewBlocks>('GET', 'review', {
    query: { page, pageSize: ADMIN_PAGE_SIZE, category, minConfidence },
  })
}

export function fetchReviewCategories() {
  return adminRequest<CategoryCount[]>('GET', 'review/categories')
}

export function choose(itemId: number, candidateId: number) {
  return adminRequest<void>('POST', `review/${itemId}/choose`, { body: { candidateId } })
}

/** „Keiner passt“: lehnt alle Kandidaten der Zeile ab */
export function none(itemId: number) {
  return adminRequest<void>('POST', `review/${itemId}/none`)
}

export function bulkChoose(pairs: ReviewPair[]) {
  return adminRequest<BulkChooseResult>('POST', 'review/bulk-choose', { body: { pairs } })
}

export function fetchUnmatched(page: number) {
  return adminRequest<PagedUnmatchedRows>('GET', 'unmatched', {
    query: { page, pageSize: ADMIN_PAGE_SIZE },
  })
}

/** Verknüpft eine Zeile ohne Treffer mit einer Produktseite von Open Food Facts */
export function link(itemId: number, url: string) {
  return adminRequest<void>('POST', `unmatched/${itemId}/link`, { body: { url } })
}

/** Wie shouldRetry, aber ohne 503: Im Admin heißt das „nicht eingerichtet“, Wiederholen hilft nicht. */
export function shouldRetryAdmin(failureCount: number, error: Error): boolean {
  if (error instanceof ApiError && error.status === 503) {
    return false
  }
  return shouldRetry(failureCount, error)
}

type RequestOptions = {
  query?: Record<string, string | number | undefined>
  body?: unknown
}

async function adminRequest<T>(
  method: 'GET' | 'POST',
  path: string,
  { query = {}, body }: RequestOptions = {},
): Promise<T> {
  const url = new URL(`/api/v1/admin/${path}`, window.location.origin)
  for (const [name, value] of Object.entries(query)) {
    if (value !== undefined) url.searchParams.set(name, String(value))
  }

  const key = getAdminKey()
  const headers = new Headers()
  if (key !== null) headers.set('X-Admin-Key', key)
  if (body !== undefined) headers.set('Content-Type', 'application/json')

  const response = await fetch(url, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  })
  if (response.status === 401 || response.status === 503) {
    reportAccessProblem(response.status, key)
  }
  return readResponse<T>(response)
}
