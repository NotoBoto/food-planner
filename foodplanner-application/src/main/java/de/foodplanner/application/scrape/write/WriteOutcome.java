package de.foodplanner.application.scrape.write;

/** Welchen Weg eine Zeile beim Schreiben genommen hat (§6.1). */
public enum WriteOutcome {

    /** Die Seite war schon an ein Produkt gebunden; nur der Preis wurde erfasst. */
    PRICE_FOR_BOUND_PRODUCT,

    /** Die Seite beschrieb das Produkt vollständig; Produkt angelegt oder gefunden, Preis erfasst, Zeile RESOLVED. */
    ALDI_PRODUCT,

    /** Die Zeile wurde neu für {@code search-off} und das Review eingereiht. */
    QUEUED,

    /** Die Zeile war schon gespeichert und wurde nur aufgefrischt; ihr Zustand bleibt, wie er ist. */
    REFRESHED,

    /** Die Zeile liegt in einer Non-Food-Kategorie und ist jetzt {@code NOT_FOOD}; sie wird nie gesucht. */
    NOT_FOOD
}
