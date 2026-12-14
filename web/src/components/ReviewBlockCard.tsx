import { useMutation, useQueryClient } from '@tanstack/react-query'
import { choose, none } from '../api/admin'
import type { ReviewBlock, ReviewCandidate } from '../api/adminTypes'
import { ApiError } from '../api/errorHandling'
import { candidateName, isBulkEligible, refusalText } from '../api/review'
import {
  formatConfidence,
  formatGrams,
  formatKcal,
  formatPackage,
  formatPrice,
  per100,
} from '../format'
import { ErrorMessage } from './ErrorMessage'
import { ImageHoverPreview } from './ImageHoverPreview'

type Props = {
  block: ReviewBlock
  /** Ob der beste Kandidat für die Sammelfreigabe angehakt ist */
  selected: boolean
  onSelect: (selected: boolean) => void
  /** Gesperrt, solange die Sammelfreigabe läuft */
  disabled: boolean
}

// Eine gescrapte Aldi-Zeile mit ihren Kandidaten. Die Reihenfolge kommt vom Server, bester zuerst.
export function ReviewBlockCard({ block, selected, onSelect, disabled }: Props) {
  const queryClient = useQueryClient()
  // Eine Entscheidung für den Block: die ID des Kandidaten oder null für „Keiner passt“.
  const decide = useMutation({
    mutationFn: (candidateId: number | null) =>
      candidateId === null ? none(block.scrapedItemId) : choose(block.scrapedItemId, candidateId),
    // Neu laden statt den Block selbst zu entfernen, damit Seiten und Anzahlen stimmen. Die Buttons
    // bleiben gesperrt, bis die neue Liste da ist.
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['admin'] }),
    // 404: Zeile oder Kandidat gibt es nicht mehr, die Liste ist also veraltet. Auch dann neu laden,
    // die Meldung steht so lange, bis der Block verschwindet.
    onError: (error) => {
      if (error instanceof ApiError && error.status === 404) {
        return queryClient.invalidateQueries({ queryKey: ['admin'] })
      }
    },
  })
  const locked = disabled || decide.isPending
  // Ohne Einheit an der Zeile gelten Gramm, wie überall sonst (Spezifikation 6.1).
  const unit = block.unit ?? 'G'

  return (
    <article aria-label={block.rawName} className="rounded-md border border-line bg-panel p-4">
      <div className="flex items-baseline justify-between gap-4">
        <h2 className="font-semibold">
          <ImageHoverPreview imageUrl={block.imageUrl} alt={`Bild zu ${block.rawName}`}>
            <a href={block.sourceUrl} target="_blank" rel="noreferrer" className={linkClass}>
              {block.rawName}
            </a>
          </ImageHoverPreview>
        </h2>
        <p className="font-semibold whitespace-nowrap tabular-nums">
          {formatPrice(block.priceCents)}
        </p>
      </div>

      <ul className="mt-3">
        {block.candidates.map((candidate, index) => (
          <li key={candidate.id} className="border-t border-line py-3">
            <div className="flex flex-wrap items-start gap-x-4 gap-y-2">
              {/* Nur der beste Kandidat lässt sich gesammelt freigeben. Die Spalte bleibt sonst leer. */}
              <span className="w-5 pt-0.5">
                {index === 0 && (
                  <input
                    type="checkbox"
                    aria-label={`${candidateName(candidate)} auswählen`}
                    checked={selected}
                    onChange={(event) => onSelect(event.target.checked)}
                    disabled={locked}
                    className="size-4 accent-accent"
                  />
                )}
              </span>
              <CandidateInfo candidate={candidate} unit={unit} />
              <button
                type="button"
                aria-label={`${candidateName(candidate)} übernehmen`}
                onClick={() => decide.mutate(candidate.id)}
                disabled={locked}
                className={buttonClass}
              >
                Übernehmen
              </button>
            </div>
            {decide.error && decide.variables === candidate.id && (
              <div className="mt-2">
                <DecisionError error={decide.error} />
              </div>
            )}
          </li>
        ))}
      </ul>

      <div className="border-t border-line pt-3">
        <button
          type="button"
          onClick={() => decide.mutate(null)}
          disabled={locked}
          className={buttonClass}
        >
          Keiner passt
        </button>
        {decide.error && decide.variables === null && (
          <div className="mt-2">
            <DecisionError error={decide.error} />
          </div>
        )}
      </div>
    </article>
  )
}

// unit ist die Einheit der Aldi-Zeile, sie gilt auch für die Kandidaten (Spezifikation 5.4).
function CandidateInfo({ candidate, unit }: { candidate: ReviewCandidate; unit: string }) {
  const name = candidateName(candidate)
  const size =
    candidate.packageGrams === null
      ? 'Keine Packungsgröße'
      : formatPackage(candidate.packageGrams, unit) +
        (candidate.packageGramsFromScrapedName ? ' (aus dem Aldi-Namen)' : '')

  return (
    <div className="min-w-0 flex-1 basis-60">
      <p>
        <ImageHoverPreview imageUrl={candidate.imageUrl} alt={`Bild zu ${name}`}>
          <a href={candidate.offUrl} target="_blank" rel="noreferrer" className={linkClass}>
            {name}
          </a>
        </ImageHoverPreview>{' '}
        <span
          className={`ml-1 rounded-md px-1.5 py-0.5 text-sm whitespace-nowrap tabular-nums ${
            isBulkEligible(candidate) ? 'bg-accent-soft text-accent' : 'text-ink-muted'
          }`}
        >
          {candidate.confidence === null ? 'von Hand' : formatConfidence(candidate.confidence)}
        </span>
      </p>
      <p className="mt-1 text-sm text-ink-muted">
        {[candidate.brand, size].filter(Boolean).join(' · ')}
      </p>
      <p className="text-sm text-ink-muted tabular-nums">
        {per100(unit)}: {formatKcal(candidate.kcal100g)} · Fett {formatGrams(candidate.fat100g)} ·
        Kohlenhydrate {formatGrams(candidate.carbs100g)} · Eiweiß{' '}
        {formatGrams(candidate.protein100g)}
      </p>
    </div>
  )
}

// Bei einer 409 mit bekanntem Grund der Text aus web/DESIGN.md, sonst title und detail vom Server.
function DecisionError({ error }: { error: Error }) {
  const text = error instanceof ApiError ? refusalText(error.problem?.reason) : undefined
  return text === undefined ? (
    <ErrorMessage error={error} />
  ) : (
    <p role="alert" className="text-sm text-danger">
      {text}.
    </p>
  )
}

const linkClass = 'text-accent underline focus-visible:outline-2 focus-visible:outline-accent'

const buttonClass =
  'rounded-md border border-line-strong px-3 py-1.5 text-sm hover:bg-accent-soft disabled:cursor-not-allowed disabled:opacity-50 disabled:hover:bg-transparent'
