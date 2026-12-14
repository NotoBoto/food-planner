import type { BulkOutcome, ReviewCandidate } from './adminTypes'

/** Über diesem Wert kommt ein Kandidat für „Alle ab 90 % auswählen“ in Frage (Spezifikation 6.2: > 0,90) */
const BULK_CONFIDENCE = 0.9

export function isBulkEligible(candidate: ReviewCandidate): boolean {
  // Ein von Hand verknüpfter Kandidat hat keine Konfidenz und kommt nie in Frage.
  return candidate.confidence !== null && candidate.confidence > BULK_CONFIDENCE
}

/** Name für Anzeige und Beschriftungen. Bei Open Food Facts fehlt er manchmal, dann zählt der Barcode. */
export function candidateName(candidate: ReviewCandidate): string {
  return candidate.name ?? `Ohne Namen (${candidate.offCode})`
}

/** Auswahl im Konfidenz-Filter. Unter 55 % speichert die Suche keine Kandidaten (Spezifikation 6.2). */
export const CONFIDENCE_PRESETS = [0.7, 0.8, 0.9]

// Texte aus web/DESIGN.md, „Review“
const REFUSALS: Record<string, string> = {
  REFUSED_NO_PACKAGE_SIZE: 'Keine Packungsgröße, daraus lässt sich kein Preis machen',
  REFUSED_OFF_CODE_TAKEN: 'Dieses Open-Food-Facts-Produkt gehört schon zu einem anderen Produkt',
}

/** Text zum reason einer 409, undefined bei einem unbekannten oder fehlenden Grund */
export function refusalText(reason: string | undefined): string | undefined {
  return reason === undefined ? undefined : REFUSALS[reason]
}

const OUTCOMES: Record<BulkOutcome['result'], string> = {
  APPROVED: 'Übernommen',
  ALREADY_DECIDED: 'Wurde schon entschieden',
  REFUSED_NO_PACKAGE_SIZE: REFUSALS.REFUSED_NO_PACKAGE_SIZE,
  REFUSED_OFF_CODE_TAKEN: REFUSALS.REFUSED_OFF_CODE_TAKEN,
  NOT_FOUND: 'Zeile oder Kandidat gibt es nicht mehr',
}

/** Text zum Ergebnis eines Paares der Sammelfreigabe */
export function outcomeText(result: BulkOutcome['result']): string {
  // Einen Wert, den #24 anders nennt, lieber roh zeigen als gar nicht.
  return OUTCOMES[result] ?? result
}
