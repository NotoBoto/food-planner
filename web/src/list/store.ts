import { useSyncExternalStore } from 'react'
import type { ProductSummary } from '../api/types'
import { canAdd, listReducer, type ListAction } from './listReducer'
import { emptyList, readList, STORAGE_KEY, writeList, type ShoppingList } from './storage'

// Die Einkaufsliste für die ganze App: Suche, Kopfzeile und Listenseite lesen dieselbe Liste.
// Jede Änderung landet sofort im localStorage.

type ListState = {
  list: ShoppingList
  /** Gesetzt, wenn die gespeicherte Liste abgelehnt wurde. Dann wird nichts überschrieben. */
  rejected: 'version' | 'invalid' | null
  /** Zählt hoch, wenn die Liste von außen kommt (Import, anderer Tab). Eingabefelder fangen dann neu an. */
  revision: number
}

let state = load()
const listeners = new Set<() => void>()

function load(revision = 0): ListState {
  const result = readList()
  return result.ok
    ? { list: result.list, rejected: null, revision }
    : { list: emptyList, rejected: result.reason, revision }
}

function setState(next: ListState) {
  state = next
  listeners.forEach((listener) => listener())
}

/** Ändert die Liste. Solange die gespeicherte Liste abgelehnt ist, passiert nichts. */
export function changeList(action: ListAction): void {
  if (state.rejected) {
    return
  }
  const list = listReducer(state.list, action)
  if (list !== state.list) {
    writeList(list)
    const revision = action.type === 'replace' ? state.revision + 1 : state.revision
    setState({ list, rejected: null, revision })
  }
}

/** Verwirft eine abgelehnte gespeicherte Liste und fängt leer an. */
export function discardStoredList(): void {
  writeList(emptyList)
  setState({ list: emptyList, rejected: null, revision: state.revision + 1 })
}

/** Liest die Liste neu aus dem localStorage, z. B. nach einer Änderung in einem anderen Tab. */
export function reloadList(): void {
  setState(load(state.revision + 1))
}

export function addToList(product: ProductSummary): void {
  changeList({ type: 'add', product, now: new Date().toISOString() })
}

/** Ob das „+“ für dieses Produkt aktiv ist */
export function canAddToList(current: ListState, productKey: string): boolean {
  return current.rejected === null && canAdd(current.list, productKey)
}

export function useShoppingList(): ListState {
  return useSyncExternalStore(subscribe, () => state)
}

function subscribe(listener: () => void) {
  listeners.add(listener)
  return () => {
    listeners.delete(listener)
  }
}

// Ein anderer Tab hat die Liste geändert: neu einlesen, damit hier nichts Veraltetes gespeichert wird.
window.addEventListener('storage', (event) => {
  if (event.key === STORAGE_KEY) {
    reloadList()
  }
})
