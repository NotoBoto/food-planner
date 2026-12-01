import { useId, useState } from 'react'
import type { GoalProgress } from '../api/types'
import { centsToEuroInput, formatCount, formatPrice, parseEuroToCents } from '../format'
import { MAX_GOAL, MIN_GOAL } from '../limits'
import type { Goals } from '../list/storage'

type GoalKey = keyof Goals

const FIELDS: { key: GoalKey; label: string; progress: keyof GoalProgress }[] = [
  { key: 'protein', label: 'Eiweiß (g)', progress: 'proteinPct' },
  { key: 'fat', label: 'Fett (g)', progress: 'fatPct' },
  { key: 'carbs', label: 'Kohlenhydrate (g)', progress: 'carbsPct' },
  { key: 'kcal', label: 'Energie (kcal)', progress: 'kcalPct' },
  { key: 'budgetCents', label: 'Budget (€)', progress: 'budgetPct' },
]

const noGoals: Goals = { protein: null, fat: null, carbs: null, kcal: null, budgetCents: null }

type Props = {
  goals: Goals | null
  progress: GoalProgress | null | undefined
  onChange: (goals: Goals) => void
}

// Ziele neben dem Bon. Jedes Feld ist einzeln optional, ein leeres Feld heißt kein Ziel.
// Den Fortschritt rechnet der Server, hier wird er nur angezeigt.
export function GoalsPanel({ goals, progress, onChange }: Props) {
  const current = goals ?? noGoals
  return (
    <section aria-labelledby="goals-heading" className="flex flex-col gap-4">
      <h2 id="goals-heading" className="font-semibold">
        Ziele
      </h2>
      {FIELDS.map((field) => (
        <GoalField
          key={field.key}
          label={field.label}
          isBudget={field.key === 'budgetCents'}
          value={current[field.key]}
          percent={progress?.[field.progress] ?? null}
          onChange={(value) => onChange({ ...current, [field.key]: value })}
        />
      ))}
    </section>
  )
}

type GoalFieldProps = {
  label: string
  isBudget: boolean
  value: number | null
  percent: number | null
  onChange: (value: number | null) => void
}

function GoalField({ label, isBudget, value, percent, onChange }: GoalFieldProps) {
  const hintId = useId()
  const [text, setText] = useState(() => toText(value, isBudget))
  const invalid = parseGoal(text, isBudget) === undefined

  // Ändert sich das Ziel von außen (anderer Tab), das Feld nachziehen. Die eigene Eingabe, etwa
  // „40,“ beim Tippen von „40,5“, bleibt dabei stehen.
  const [syncedValue, setSyncedValue] = useState(value)
  if (value !== syncedValue) {
    setSyncedValue(value)
    if (parseGoal(text, isBudget) !== value) {
      setText(toText(value, isBudget))
    }
  }

  function edit(next: string) {
    setText(next)
    const parsed = parseGoal(next, isBudget)
    // Ungültiges wird nicht gespeichert, es gilt weiter das bisherige Ziel.
    if (parsed !== undefined) {
      onChange(parsed)
    }
  }

  return (
    <div className="flex flex-col gap-1 text-sm">
      <label className="flex flex-col gap-1">
        {label}
        <input
          inputMode={isBudget ? 'decimal' : 'numeric'}
          value={text}
          onChange={(event) => edit(event.target.value)}
          aria-invalid={invalid}
          aria-describedby={invalid ? hintId : undefined}
          className={`h-10 rounded-md border bg-white px-3 text-base focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${invalid ? 'border-danger' : 'border-line-strong'}`}
        />
      </label>
      {invalid && (
        <span id={hintId} className="text-danger">
          {isBudget
            ? `Bitte einen Betrag zwischen ${formatPrice(MIN_GOAL)} und ${formatPrice(MAX_GOAL)} eingeben.`
            : `Bitte eine ganze Zahl zwischen ${MIN_GOAL} und ${formatCount(MAX_GOAL)} eingeben.`}
        </span>
      )}
      {percent !== null && <Progress label={label} percent={percent} overIsBad={isBudget} />}
    </div>
  )
}

// Über 100 % wird nur das Budget rot. Bei Nährwerten ist offen, ob ein Ziel Minimum oder Maximum ist.
function Progress({
  label,
  percent,
  overIsBad,
}: {
  label: string
  percent: number
  overIsBad: boolean
}) {
  const over = overIsBad && percent > 100
  return (
    <div className="flex items-center gap-2">
      <div
        role="progressbar"
        aria-label={`Fortschritt ${label}`}
        aria-valuemin={0}
        aria-valuemax={100}
        aria-valuenow={Math.min(percent, 100)}
        aria-valuetext={`${percent} %`}
        className="h-2 flex-1 overflow-hidden rounded-full bg-line"
      >
        <div
          className={`h-full ${over ? 'bg-danger' : 'bg-accent'}`}
          style={{ width: `${Math.min(percent, 100)}%` }}
        />
      </div>
      <span className={`tabular-nums ${over ? 'text-danger' : 'text-ink-muted'}`}>
        {percent}&nbsp;%
      </span>
    </div>
  )
}

function toText(value: number | null, isBudget: boolean): string {
  if (value === null) {
    return ''
  }
  return isBudget ? centsToEuroInput(value) : String(value)
}

/** Leer → null (kein Ziel), gültig → Zahl, ungültig → undefined */
function parseGoal(text: string, isBudget: boolean): number | null | undefined {
  const trimmed = text.trim()
  if (trimmed === '') {
    return null
  }
  const value = isBudget
    ? parseEuroToCents(trimmed)
    : /^\d{1,10}$/.test(trimmed)
      ? Number(trimmed)
      : undefined
  return value !== undefined && value >= MIN_GOAL && value <= MAX_GOAL ? value : undefined
}
