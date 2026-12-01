import { renderHook } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { product } from '../test/handlers'
import { parseStoredList, readList, STORAGE_KEY, writeList, type ShoppingList } from './storage'
import { addToList, changeList, reloadList, useShoppingList } from './store'

const list: ShoppingList = {
  version: 1,
  items: [
    {
      productKey: 'aldi:1234567',
      quantity: 2,
      name: 'Milch 3,5%',
      priceAtAddCents: 109,
      addedAt: '2026-11-20T10:00:00Z',
    },
  ],
  goals: { protein: 120, fat: 70, carbs: 250, kcal: 2000, budgetCents: 4000 },
}

describe('Speicherung der Liste', () => {
  it('liest zurück, was sie geschrieben hat', () => {
    writeList(list)
    expect(localStorage.getItem(STORAGE_KEY)).not.toBeNull()
    expect(readList()).toEqual({ ok: true, list })
  })

  it('ist leer, wenn noch nichts gespeichert ist', () => {
    expect(readList()).toEqual({ ok: true, list: { version: 1, items: [], goals: null } })
  })

  it('nimmt einzeln fehlende Ziele an', () => {
    const partial = { ...list, goals: { ...list.goals!, fat: null, carbs: null } }
    expect(parseStoredList(JSON.stringify(partial)).ok).toBe(true)
  })

  it('lehnt eine fremde oder zukünftige Version ab', () => {
    expect(parseStoredList(JSON.stringify({ ...list, version: 2 }))).toEqual({
      ok: false,
      reason: 'version',
    })
    expect(parseStoredList(JSON.stringify({ items: [] }))).toEqual({ ok: false, reason: 'version' })
  })

  it('lehnt eine Zeile ohne Pflichtfeld ab', () => {
    const { name: _name, ...withoutName } = list.items[0]
    expect(parseStoredList(JSON.stringify({ ...list, items: [withoutName] }))).toEqual({
      ok: false,
      reason: 'invalid',
    })
  })

  it('lehnt ein Produkt ab, das zweimal vorkommt', () => {
    const twice = { ...list, items: [list.items[0], { ...list.items[0], quantity: 1 }] }
    expect(parseStoredList(JSON.stringify(twice))).toEqual({ ok: false, reason: 'invalid' })
  })

  it('lehnt Werte außerhalb der Grenzen und kaputtes JSON ab', () => {
    const tooMany = { ...list, items: [{ ...list.items[0], quantity: 1001 }] }
    const zeroGoal = { ...list, goals: { ...list.goals!, kcal: 0 } }
    expect(parseStoredList(JSON.stringify(tooMany)).ok).toBe(false)
    expect(parseStoredList(JSON.stringify(zeroGoal)).ok).toBe(false)
    expect(parseStoredList('{kaputt').ok).toBe(false)
  })

  it('liest nach dem Hinzufügen aus der Suche alles wieder ein', () => {
    addToList(product())
    const result = readList()
    expect(result.ok).toBe(true)
    expect(result.ok && result.list.items[0]).toMatchObject({
      productKey: 'aldi:1001',
      quantity: 1,
    })
  })

  it('überschreibt eine abgelehnte Liste nicht', () => {
    const foreign = JSON.stringify({ ...list, version: 2 })
    localStorage.setItem(STORAGE_KEY, foreign)
    reloadList()

    addToList(product())
    changeList({ type: 'clear' })

    expect(localStorage.getItem(STORAGE_KEY)).toBe(foreign)
    const { result } = renderHook(() => useShoppingList())
    expect(result.current.rejected).toBe('version')
  })
})
