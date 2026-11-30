// Grenzen des Servers (Spezifikation 7.2). Die Liste speichert nur, was hier durchgeht, damit sie
// beim nächsten Laden nicht abgelehnt wird.

/** Höchstens so viele Produkte auf der Liste */
export const MAX_ITEMS = 200

/** Menge einer Zeile in ganzen Packungen */
export const MIN_QUANTITY = 1
export const MAX_QUANTITY = 1000

/** Preis beim Hinzufügen in Cent */
export const MIN_PRICE_CENTS = 1
export const MAX_PRICE_CENTS = 100_000

/** Jedes Ziel, auch das Budget in Cent (Integer.MAX_VALUE in Java) */
export const MIN_GOAL = 1
export const MAX_GOAL = 2_147_483_647

/** Länge eines productKey */
export const MAX_KEY_LENGTH = 64
