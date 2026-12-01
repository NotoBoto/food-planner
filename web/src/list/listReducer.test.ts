import { describe, expect, it } from 'vitest'
import { MAX_ITEMS, MAX_QUANTITY } from '../limits'
import { canAdd, isFull, listReducer, type ListAction } from './listReducer'
import { emptyList, type ShoppingList } from './storage'

const milk = { productKey: 'aldi:1', name: 'Vollmilch 3,5 %', priceCents: 109 }
const firstAdd: ListAction = { type: 'add', product: milk, now: '2026-11-20T10:00:00Z' }

function apply(list: ShoppingList, ...actions: ListAction[]): ShoppingList {
  return actions.reduce(listReducer, list)
}

const noGoals = { protein: null, fat: null, carbs: null, kcal: null, budgetCents: null }

describe('listReducer', () => {
  it('legt beim Hinzufügen eine Zeile mit Preis und Zeitpunkt an', () => {
    expect(apply(emptyList, firstAdd).items).toEqual([
      {
        productKey: 'aldi:1',
        quantity: 1,
        name: 'Vollmilch 3,5 %',
        priceAtAddCents: 109,
        addedAt: '2026-11-20T10:00:00Z',
      },
    ])
  })

  it('erhöht beim erneuten Hinzufügen die Menge und behält Preis und Zeitpunkt', () => {
    const later: ListAction = {
      type: 'add',
      product: { ...milk, priceCents: 129 },
      now: '2026-11-25T10:00:00Z',
    }
    const [item] = apply(emptyList, firstAdd, later).items
    expect(item).toMatchObject({
      quantity: 2,
      priceAtAddCents: 109,
      addedAt: '2026-11-20T10:00:00Z',
    })
  })

  it('behält Preis und Zeitpunkt beim Ändern der Menge', () => {
    const [item] = apply(emptyList, firstAdd, {
      type: 'setQuantity',
      productKey: 'aldi:1',
      quantity: 5,
    }).items
    expect(item).toMatchObject({
      quantity: 5,
      priceAtAddCents: 109,
      addedAt: '2026-11-20T10:00:00Z',
    })
  })

  it('setzt Preis und Zeitpunkt neu, wenn das Produkt entfernt und wieder hinzugefügt wird', () => {
    const again: ListAction = {
      type: 'add',
      product: { ...milk, priceCents: 129 },
      now: '2026-11-25T10:00:00Z',
    }
    const list = apply(emptyList, firstAdd, { type: 'remove', productKey: 'aldi:1' }, again)
    expect(list.items).toHaveLength(1)
    expect(list.items[0]).toMatchObject({
      quantity: 1,
      priceAtAddCents: 129,
      addedAt: '2026-11-25T10:00:00Z',
    })
  })

  it('leert die Liste und behält die Ziele', () => {
    const goals = { ...noGoals, protein: 120 }
    const list = apply(emptyList, firstAdd, { type: 'setGoals', goals }, { type: 'clear' })
    expect(list.items).toEqual([])
    expect(list.goals).toEqual(goals)
  })

  it('hält die Menge zwischen 1 und 1000', () => {
    const setTo = (quantity: number) =>
      apply(emptyList, firstAdd, { type: 'setQuantity', productKey: 'aldi:1', quantity }).items[0]
        .quantity
    expect(setTo(0)).toBe(1)
    expect(setTo(-3)).toBe(1)
    expect(setTo(1001)).toBe(MAX_QUANTITY)
  })

  it('fügt bei 1000 Stück nichts mehr hinzu', () => {
    const list = apply(emptyList, firstAdd, {
      type: 'setQuantity',
      productKey: 'aldi:1',
      quantity: MAX_QUANTITY,
    })
    expect(canAdd(list, 'aldi:1')).toBe(false)
    expect(apply(list, firstAdd).items[0].quantity).toBe(MAX_QUANTITY)
  })

  it('nimmt bei 200 Produkten kein neues mehr an, vorhandene aber schon', () => {
    const adds = Array.from({ length: MAX_ITEMS }, (_, i): ListAction => ({
      type: 'add',
      product: { productKey: `aldi:${i}`, name: `Produkt ${i}`, priceCents: 100 },
      now: '2026-11-20T10:00:00Z',
    }))
    const full = apply(emptyList, ...adds)
    expect(isFull(full)).toBe(true)
    expect(canAdd(full, 'aldi:neu')).toBe(false)
    expect(canAdd(full, 'aldi:0')).toBe(true)

    const extra: ListAction = {
      type: 'add',
      product: { productKey: 'aldi:neu', name: 'Neu', priceCents: 100 },
      now: '2026-11-20T10:00:00Z',
    }
    expect(apply(full, extra).items).toHaveLength(MAX_ITEMS)
  })

  it('nimmt keinen Preis außerhalb 1 … 100 000 Cent an', () => {
    const tooExpensive: ListAction = { ...firstAdd, product: { ...milk, priceCents: 100_001 } }
    expect(apply(emptyList, tooExpensive).items).toEqual([])
  })

  it('speichert keine Ziele, wenn alle Felder leer sind', () => {
    const list = apply(
      emptyList,
      { type: 'setGoals', goals: { ...noGoals, kcal: 2000 } },
      { type: 'setGoals', goals: noGoals },
    )
    expect(list.goals).toBeNull()
  })
})
