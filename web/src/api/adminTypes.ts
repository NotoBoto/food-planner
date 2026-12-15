// Vorläufig von Hand nach §5.3/§5.4, wird mit #24 durch generierte Typen ersetzt.
// Die Komponenten importieren Admin-Typen nur aus dieser Datei, nie direkt aus schema.

export type Paged<T> = {
  items: T[]
  page: number
  pageSize: number
  totalCount: number
  totalPages: number
}

/** Ein Vorschlag aus Open Food Facts zu einer gescrapten Zeile */
export type ReviewCandidate = {
  id: number
  offCode: string
  name: string
  brand: string | null
  packageGrams: number | null
  packageGramsFromScrapedName: boolean
  /** 0…1, angezeigt als % */
  confidence: number
  offUrl: string
  protein100g: number | null
  fat100g: number | null
  carbs100g: number | null
  kcal100g: number | null
  imageUrl: string | null
}

/** Eine gescrapte Aldi-Zeile mit ihren offenen Kandidaten */
export type ReviewBlock = {
  scrapedItemId: number
  rawName: string
  priceCents: number
  sourceUrl: string
  imageUrl: string | null
  /** Bester zuerst, höchstens 5 */
  candidates: ReviewCandidate[]
}

export type UnmatchedRow = {
  scrapedItemId: number
  rawName: string
  priceCents: number
  sourceUrl: string
}

export type CategoryCount = { category: string; count: number }

export type ReviewQuery = {
  page: number
  category?: string
  minConfidence?: number
}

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
