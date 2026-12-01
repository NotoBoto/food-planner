import { ApiError, parseProblem } from './errorHandling'
import type { paths } from './schema'

// Pfade, Parameter und Antworten kommen aus den generierten Typen (openapi.json). Ein Tippfehler im Pfad,
// ein unbekannter Parameter oder ein falscher Wert wie sort: 'PRICE_ASC' fallen damit schon beim Bauen auf.

/** Alle Pfade, die ein GET mit 200-Antwort haben, z. B. '/api/v1/catalog/info' */
export type GetPath = {
  [P in keyof paths]: paths[P] extends { get: { responses: { 200: unknown } } } ? P : never
}[keyof paths]

/** Was der Pfad bei 200 zurückgibt */
export type GetResponse<P extends GetPath> =
  paths[P]['get']['responses'][200]['content']['application/json']

/** Welche Query-Parameter der Pfad annimmt */
export type GetQuery<P extends GetPath> = paths[P]['get']['parameters']['query']

// Holt Daten von der API. Bei einem Fehler wird eine ApiError geworfen.
export async function apiGet<P extends GetPath>(
  path: P,
  query?: GetQuery<P>,
): Promise<GetResponse<P>> {
  // Volle Adresse, damit derselbe Code im Browser und in den Tests (Node) funktioniert.
  const url = new URL(path, window.location.origin)
  for (const [key, value] of Object.entries(query ?? {})) {
    if (value !== undefined && value !== null && value !== '') {
      url.searchParams.set(key, String(value))
    }
  }

  return readResponse<GetResponse<P>>(await fetch(url))
}

/** Alle Pfade, die ein POST mit 200-Antwort haben, z. B. '/api/v1/shopping-list/summary' */
export type PostPath = {
  [P in keyof paths]: paths[P] extends { post: { responses: { 200: unknown } } } ? P : never
}[keyof paths]

/** Was der Pfad als JSON-Body erwartet */
export type PostBody<P extends PostPath> = NonNullable<
  paths[P]['post']['requestBody']
>['content']['application/json']

/** Was der Pfad bei 200 zurückgibt */
export type PostResponse<P extends PostPath> =
  paths[P]['post']['responses'][200]['content']['application/json']

// Schickt JSON an die API, z. B. die Einkaufsliste zum Ausrechnen. Bei einem Fehler wird eine ApiError geworfen.
export async function apiPost<P extends PostPath>(
  path: P,
  body: PostBody<P>,
): Promise<PostResponse<P>> {
  const response = await fetch(new URL(path, window.location.origin), {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  })
  return readResponse<PostResponse<P>>(response)
}

async function readResponse<T>(response: Response): Promise<T> {
  if (!response.ok) {
    const body = await response.json().catch(() => null)
    throw new ApiError(response.status, parseProblem(body))
  }
  return (await response.json()) as T
}
