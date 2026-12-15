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

type GetParameters<P extends GetPath> = paths[P]['get']['parameters']

/** Query- und Pfad-Parameter, z. B. { query: { q: 'milch' } } oder { path: { id: 42 } } */
export type GetParams<P extends GetPath> = {
  query?: GetParameters<P>['query']
} & (GetParameters<P> extends {
  path: infer Path
}
  ? { path: Path }
  : unknown)

// Hat der Pfad einen Platzhalter wie {id}, sind die Parameter Pflicht, sonst nicht.
type GetArgs<P extends GetPath> =
  GetParameters<P> extends { path: object } ? [params: GetParams<P>] : [params?: GetParams<P>]

// Holt Daten von der API. Bei einem Fehler wird eine ApiError geworfen.
export async function apiGet<P extends GetPath>(
  path: P,
  ...[params]: GetArgs<P>
): Promise<GetResponse<P>> {
  const { query, path: pathValues } = (params ?? {}) as {
    query?: Record<string, unknown>
    path?: Record<string, string | number>
  }
  // {id} durch den Wert ersetzen: /api/v1/products/{id} → /api/v1/products/42
  const filled = path.replace(/\{(\w+)\}/g, (_, key: string) =>
    encodeURIComponent(String(pathValues?.[key])),
  )
  // Volle Adresse, damit derselbe Code im Browser und in den Tests (Node) funktioniert.
  const url = new URL(filled, window.location.origin)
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

// Liest die Antwort. Eine 204 hat keinen Inhalt und ergibt undefined.
export async function readResponse<T>(response: Response): Promise<T> {
  if (!response.ok) {
    const body = await response.json().catch(() => null)
    throw new ApiError(response.status, parseProblem(body))
  }
  if (response.status === 204) {
    return undefined as T
  }
  return (await response.json()) as T
}
