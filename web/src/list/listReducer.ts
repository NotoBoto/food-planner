import { MAX_ITEMS, MAX_PRICE_CENTS, MAX_QUANTITY, MIN_PRICE_CENTS, MIN_QUANTITY } from '../limits'
import type { Goals, ShoppingList } from './storage'

/** Was beim Hinzufügen von einem Produkt gebraucht wird */
export type ProductToAdd = { productKey: string; name: string; priceCents: number }

export type ListAction =
  | { type: 'add'; product: ProductToAdd; now: string }
  | { type: 'setQuantity'; productKey: string; quantity: number }
  | { type: 'remove'; productKey: string }
  | { type: 'clear' }
  | { type: 'setGoals'; goals: Goals }
  | { type: 'replace'; list: ShoppingList }

// Alle Änderungen an der Liste. Gibt immer eine neue Liste zurück und hält die Grenzen aus limits.ts ein.
export function listReducer(list: ShoppingList, action: ListAction): ShoppingList {
  switch (action.type) {
    case 'add': {
      const { product, now } = action
      const existing = list.items.find((item) => item.productKey === product.productKey)
      // Steht das Produkt schon drauf: eine Packung mehr, Preis und Zeitpunkt vom ersten Mal bleiben.
      if (existing) {
        return setQuantity(list, product.productKey, existing.quantity + 1)
      }
      if (!canAddNew(list) || !priceFits(product.priceCents)) {
        return list
      }
      const item = {
        productKey: product.productKey,
        quantity: 1,
        name: product.name,
        priceAtAddCents: product.priceCents,
        addedAt: now,
      }
      return { ...list, items: [...list.items, item] }
    }
    case 'setQuantity':
      return setQuantity(list, action.productKey, action.quantity)
    case 'remove':
      return { ...list, items: list.items.filter((item) => item.productKey !== action.productKey) }
    case 'clear':
      return { ...list, items: [] }
    // Import: Liste und Ziele aus der Datei übernehmen. Geprüft hat sie vorher das zod-Schema.
    case 'replace':
      return action.list
    case 'setGoals': {
      // Sind alle Felder leer, gibt es keine Ziele (goals: null statt eines leeren Objekts).
      const anyGoal = Object.values(action.goals).some((value) => value !== null)
      return { ...list, goals: anyGoal ? action.goals : null }
    }
  }
}

/** Ob das Produkt noch auf die Liste passt: neu bei unter 200 Zeilen, vorhanden bei unter 1000 Stück */
export function canAdd(list: ShoppingList, productKey: string): boolean {
  const existing = list.items.find((item) => item.productKey === productKey)
  return existing ? existing.quantity < MAX_QUANTITY : canAddNew(list)
}

export function isFull(list: ShoppingList): boolean {
  return !canAddNew(list)
}

function canAddNew(list: ShoppingList): boolean {
  return list.items.length < MAX_ITEMS
}

function priceFits(cents: number): boolean {
  return Number.isInteger(cents) && cents >= MIN_PRICE_CENTS && cents <= MAX_PRICE_CENTS
}

// Menge auf 1 … 1000 begrenzen. Preis und Zeitpunkt des Hinzufügens bleiben dabei.
function setQuantity(list: ShoppingList, productKey: string, quantity: number): ShoppingList {
  const clamped = Math.min(MAX_QUANTITY, Math.max(MIN_QUANTITY, Math.round(quantity)))
  return {
    ...list,
    items: list.items.map((item) =>
      item.productKey === productKey ? { ...item, quantity: clamped } : item,
    ),
  }
}
