import { z } from 'zod'
import {
  MAX_GOAL,
  MAX_ITEMS,
  MAX_KEY_LENGTH,
  MAX_PRICE_CENTS,
  MAX_QUANTITY,
  MIN_GOAL,
  MIN_PRICE_CENTS,
  MIN_QUANTITY,
} from '../limits'

// Das Format der Einkaufsliste im Browser (Spezifikation 7.2). Alle Felder einer Zeile sind Pflicht.

export const STORAGE_KEY = 'foodplanner.list.v1'

const itemSchema = z.object({
  productKey: z.string().min(1).max(MAX_KEY_LENGTH),
  quantity: z.number().int().min(MIN_QUANTITY).max(MAX_QUANTITY),
  name: z.string(),
  priceAtAddCents: z.number().int().min(MIN_PRICE_CENTS).max(MAX_PRICE_CENTS),
  addedAt: z.iso.datetime(),
})

// Jedes Ziel ist einzeln optional. null heißt kein Ziel, 0 lehnt die API ab.
const goal = z.number().int().min(MIN_GOAL).max(MAX_GOAL).nullable()

const goalsSchema = z.object({
  protein: goal,
  fat: goal,
  carbs: goal,
  kcal: goal,
  budgetCents: goal,
})

const listSchema = z.object({
  version: z.literal(1),
  items: z
    .array(itemSchema)
    .max(MAX_ITEMS)
    // Wie der Server: Jedes Produkt steht höchstens einmal auf der Liste.
    .refine(
      (items) => new Set(items.map((item) => item.productKey)).size === items.length,
      'jeder productKey darf nur einmal vorkommen',
    ),
  goals: goalsSchema.nullable(),
})

export type ListItem = z.infer<typeof itemSchema>
export type Goals = z.infer<typeof goalsSchema>
export type ShoppingList = z.infer<typeof listSchema>

export const emptyList: ShoppingList = { version: 1, items: [], goals: null }

/** Ergebnis beim Lesen: die Liste, oder warum sie abgelehnt wurde */
export type LoadResult =
  { ok: true; list: ShoppingList } | { ok: false; reason: 'version' | 'invalid' }

/** Prüft einen gespeicherten Text. Zuerst die Version, damit ein anderes Format nicht als kaputt gilt. */
export function parseStoredList(text: string): LoadResult {
  let data: unknown
  try {
    data = JSON.parse(text)
  } catch {
    return { ok: false, reason: 'invalid' }
  }
  if (!z.object({ version: z.literal(1) }).safeParse(data).success) {
    return { ok: false, reason: 'version' }
  }
  const result = listSchema.safeParse(data)
  return result.success ? { ok: true, list: result.data } : { ok: false, reason: 'invalid' }
}

/** Liest die Liste aus dem localStorage. Ist dort nichts gespeichert, ist sie leer. */
export function readList(): LoadResult {
  let text: string | null = null
  try {
    text = localStorage.getItem(STORAGE_KEY)
  } catch {
    // Privater Modus oder gesperrter Speicher: dann eben eine leere Liste
  }
  return text === null ? { ok: true, list: emptyList } : parseStoredList(text)
}

export function writeList(list: ShoppingList): void {
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(list))
  } catch {
    // Speicher voll oder gesperrt: Die Liste gilt dann nur bis zum Neuladen.
  }
}
