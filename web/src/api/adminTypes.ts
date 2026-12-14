import type { components, operations } from './schema'

// Kurznamen für die Admin-Typen, wie in types.ts. Die Komponenten importieren Admin-Typen nur aus
// dieser Datei, nie direkt aus schema.
type Schemas = components['schemas']

/** Ein Vorschlag aus Open Food Facts zu einer gescrapten Zeile */
export type ReviewCandidate = Schemas['ReviewCandidate']
/** Eine gescrapte Aldi-Zeile mit ihren offenen Kandidaten, bester zuerst, höchstens 5 */
export type ReviewBlock = Schemas['ReviewBlock']
export type UnmatchedRow = Schemas['UnmatchedRow']
export type CategoryCount = Schemas['CategoryCount']
export type PagedReviewBlocks = Schemas['PagedResultReviewBlock']
export type PagedUnmatchedRows = Schemas['PagedResultUnmatchedRow']

type ReviewParams = NonNullable<operations['review']['parameters']['query']>
/** Filter und Seite von GET /admin/review; pageSize setzt admin.ts */
export type ReviewQuery = { page: number } & Pick<ReviewParams, 'category' | 'minConfidence'>

// Die schreibenden Endpunkte kommen erst mit Teil 2 von #24. Bis dahin stehen ihre Typen hier von
// Hand nach §5.3.

export type ReviewPair = { scrapedItemId: number; candidateId: number }

export type BulkOutcome = ReviewPair & {
  result:
    | 'APPROVED'
    | 'ALREADY_DECIDED'
    | 'REFUSED_NO_PACKAGE_SIZE'
    | 'REFUSED_OFF_CODE_TAKEN'
    | 'NOT_FOUND'
}

export type BulkChooseResult = {
  approvedCount: number
  refusedCount: number
  outcomes: BulkOutcome[]
}
