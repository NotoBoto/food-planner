# FoodPlanner – Oberflächendesign

## Technik

React 19 mit Vite und TypeScript, React Router für die vier Seiten, TanStack Query für die
API-Aufrufe und Tailwind 4 fürs Styling. zod prüft alles, was aus dem localStorage oder aus einer
importierten Datei kommt.

Kein Next.js: Das Backend ist Spring Boot, ein zweiter Server würde nur Anfragen durchreichen.
Die Einkaufsliste liegt ohnehin im Browser, und Suchmaschinen spielen keine Rolle. Vite baut
statische Dateien, die im Docker-Setup ein einfacher Webserver ausliefert. Dieser reicht `/api` an
die API durch, genau wie Vite beim Entwickeln. Das Frontend ruft die API also immer über dieselbe
Adresse auf und braucht weder eine API-URL zur Bauzeit noch CORS.

Die Typen der API kommen aus `web/openapi.json`, die das API-Modul mit springdoc erzeugt.
`npm run api:types` macht daraus `src/api/schema.d.ts`, das läuft auch nach `npm install` und vor
jedem Build. Ändert sich ein Endpunkt oder DTO, schlägt der Test `OpenApiSpecTest` fehl. Dann die
Datei neu schreiben und mit committen, in IntelliJ über die Run Configuration „OpenAPI-Spezifikation
neu schreiben“ oder auf der Kommandozeile mit
`./mvnw -pl foodplanner-api -am test -Dtest=OpenApiSpecTest -Dsurefire.failIfNoSpecifiedTests=false -Dopenapi.write=true`.

`apiGet` nimmt Pfad, Query-Parameter und Antwort direkt aus diesen Typen, ein Tippfehler im Pfad oder
ein unbekannter Parameter fällt also schon beim Bauen auf.

TypeScript bleibt bei 5.9, weil `openapi-typescript` TypeScript 7 noch nicht unterstützt. Vor einem
Update auf 7 prüfen, ob `npm run api:types` noch läuft. Weil die Typen nach `npm install` entstehen,
muss `openapi.json` im Dockerfile vor `npm ci` kopiert werden (`COPY package*.json openapi.json ./`).

## Abweichungen von der Spezifikation

Vorschläge, die das Team noch abnicken muss. Bis dahin gilt die Spezifikation
(`docs/2026-10-12-foodplanner-design.md`).

- Weniger Frontend-Tests als in der Spezifikation: Vitest für Listenlogik, Formatierung und
  Export/Import, dazu ein paar Komponententests. MSW nur dort, wo es ohne nicht geht.

## Gestaltung

Schlicht und hell, eine Akzentfarbe, Rahmen statt Schatten. Keine Farbverläufe, keine Emojis,
keine Werbetexte. Wer die App öffnet, landet direkt in der Suche. Systemschrift statt Webfont,
das spart einen zusätzlichen Download.

Die Farben stehen als Tailwind-Theme in `web/src/index.css`. Die Standardpalette ist abgeschaltet,
andere Farben gibt es nicht.

```css
@theme {
  --color-*: initial;
  --color-white: #ffffff;
  --color-surface: #fafaf7;      /* Seitenhintergrund */
  --color-panel: #ffffff;        /* Karten, Kassenbon, Felder */
  --color-line: #e4e2dc;         /* Rahmen, Trennlinien */
  --color-line-strong: #8b8e86;  /* Rahmen von Feldern und Buttons */
  --color-ink: #1d1f1c;          /* Text */
  --color-ink-muted: #5f625b;    /* Nebentext */
  --color-accent: #2f5d3a;       /* Buttons, Links, günstiger */
  --color-accent-soft: #e6eee6;  /* Hover, Konfidenz ab 90 % */
  --color-danger: #a3322a;       /* Fehler, teurer, Liste leeren */
  --color-danger-soft: #fbeeec;  /* Hintergrund von Fehlermeldungen */
}
```

- Grün heißt Aktion oder günstiger, Rot heißt Fehler oder teurer. Preisänderungen haben immer ein
  Vorzeichen, damit sie nicht nur über die Farbe erkennbar sind.
- Zahlen, die untereinanderstehen, rechtsbündig und mit fester Ziffernbreite (`tabular-nums`).
- Formate: `1,09 €`, `1,78 €/kg`, `3,4 g`, `64 kcal`, `500 g`, `1,5 l`, `27.10.2026`. Nährwerte
  „pro 100 g“ oder „pro 100 ml“, je nach `unit`.
- Einkaufsliste statt Warenkorb, Eiweiß statt Protein. Ansprache mit „du“.
- Inhalt höchstens 1024 px breit, Ecken 6 px, Abstände in 4-px-Schritten.
- Jedes Feld hat ein sichtbares Label, der Tastaturfokus ist sichtbar, Text hat mindestens
  4,5 : 1 Kontrast. Ab 360 px Breite gibt es kein seitliches Scrollen.

## Seiten

![Skizzen von Yaroslav, von links: Suche, Produktdetail, Einkaufsliste](skizzen.png)

Die Seiten folgen Yaroslavs Skizzen. Für das Review gibt es keine Skizze. Screenshots kommen dazu,
sobald die Seiten stehen.

Die Kopfzeile ist auf jeder Seite gleich: links der Schriftzug, daneben Suche und Einkaufsliste
mit der Anzahl der Produkte. Einen Link zum Review gibt es nicht, die Seite ist nur direkt über
`/admin` erreichbar.

### Suche `/`

- Oben Suchfeld und Sortierung, darunter die Filter: Kategorie, Preis von/bis, Eiweiß ab. Darunter
  stehen die Zahl der Produkte im Katalog und das Datum der Preise.
- Gesucht wird 300 ms nach dem letzten Tastendruck. 8 oder 13 Ziffern sind eine EAN-Suche, im
  selben Feld.
- Suchbegriff, Filter und Seite stehen in der URL. Der Zurück-Button führt so wieder zu denselben
  Treffern.
- Die Treffer stehen als Karten im Raster, vier Spalten auf dem Desktop, eine auf dem Handy, 20 pro
  Seite. Eine Karte zeigt Name, Marke, Packungsgröße, Preis, Kilo- bzw. Literpreis und Eiweiß pro
  100 g bzw. 100 ml. Ein Bild gibt es nicht, weil die API für Produkte keins liefert.
- Der Name führt zur Detailseite, „+“ legt das Produkt auf die Liste oder erhöht die Menge um 1.
- Unter dem Raster „Zurück“, „Seite 3 von 10“ und „Weiter“, am Anfang bzw. Ende ausgegraut. Ein
  neuer Suchbegriff, ein Filter oder eine andere Sortierung setzt auf Seite 1 zurück, ein
  Seitenwechsel scrollt nach oben. Eine Seite hinter der letzten (etwa aus einer alten URL) zeigt
  „Diese Seite gibt es nicht“ und einen Link zu Seite 1.
- Eine Textsuche liefert höchstens 200 Treffer, also 10 Seiten, egal wie sortiert ist. Sind es genau
  200, steht über dem Raster „Mindestens 200 Treffer, grenze die Suche ein“.
- Ungültige Eingaben in Preis und Eiweiß (z. B. „1.000,50“ oder „abc“) werden unter dem Feld markiert
  und nicht abgeschickt. Bis dahin gilt der vorherige Filter, das steht im Hinweis („Es gilt weiter
  ab 1,50 €“).
- Ist der Katalog leer (`lastScrapedAt` ist `null`), steht statt Anzahl und Datum „Der Katalog ist
  noch leer“, und Suchfeld und Filter sind ausgegraut.

### Produktdetail `/product/:id`

- Oben Name, Marke und Kategorie, darunter Preis, Packungsgröße und Kilo- bzw. Literpreis, daneben
  „Zur Liste hinzufügen“ und wie viel schon auf der Liste steht. Abweichend von der Skizze steht das oben, damit man dafür nicht
  scrollen muss.
- Darunter Nährwerte pro 100 g bzw. 100 ml und Preisverlauf als Tabellen, auf dem Desktop
  nebeneinander. Ohne abgelösten Preis steht dort „Bisher keine Preisänderung“.
- Am Ende EAN, Abteilung und die Links zu Aldi und Open Food Facts, jeweils nur, wenn es sie gibt.

### Einkaufsliste `/list`

- Die Liste sieht aus wie ein Kassenbon: Monospace-Schrift, gestrichelte Trennlinien, Summe
  unten. Das passt zu Yaroslavs Skizze und zum Drucken.
- Jede Zeile hat Name, Mengenschalter, Stückpreis, Zeilensumme und „Entfernen“, dazu Eiweiß und
  kcal pro 100 g bzw. 100 ml und die Differenz, falls sich der Preis seit dem Hinzufügen geändert
  hat. Unter den Zeilen stehen Summe, Preisänderung insgesamt und die Summen der Nährwerte.
- Neben dem Bon die fünf Ziele mit Fortschrittsbalken, auf dem Handy darunter. Jedes Ziel ist
  einzeln optional: Ein leeres Feld heißt kein Ziel und hat keinen Balken. Gespeichert wird es als
  `null`, sind alle Felder leer, ist `goals` gleich `null`. 0 nimmt das Feld nicht an, weil die API
  es ablehnt. Das Budget wird in Euro mit Komma eingegeben und in Cent gespeichert. Über 100 % wird nur das
  Budget rot, weil bei Nährwerten offen ist, ob ein Ziel Minimum oder Maximum ist.
- Oben Exportieren, Importieren und Drucken. Importieren ersetzt Liste und Ziele und fragt vorher
  nach, wenn die Liste nicht leer ist. „Liste leeren“ fragt immer nach. Beim Drucken fallen
  Buttons, Mengenschalter und Ziele weg.
- Die Grenzen aus `web/src/limits.ts` greifen schon in der Oberfläche, damit nichts gespeichert
  wird, was beim nächsten Laden abgelehnt würde. Der Mengenschalter geht von 1 bis 1000: Bei 1 ist
  „−“ ausgegraut, weg kommt eine Zeile über „Entfernen“; bei 1000 sind „+“ am Schalter, auf der
  Karte und auf der Detailseite ausgegraut. Bei 200 Produkten ist die Liste voll: „+“ und „Zur Liste
  hinzufügen“ sind für Produkte, die noch nicht draufstehen, ausgegraut, mit dem Hinweis „Die Liste
  ist voll (200 Produkte)“. Ein Budget über 21.474.836,47 € wird nicht übernommen, das Feld zeigt
  den erlaubten Bereich darunter.
- Alle Summen rechnet der Server. Während neu gerechnet wird, bleiben die alten Zahlen stehen.
- Produkte, die nicht mehr im Katalog sind, stehen unter dem Bon mit ihrem gespeicherten Namen und
  einem eigenen „Entfernen“.

### Review `/admin`

- Oben das Feld für den Admin-Schlüssel, er gilt nur für die aktuelle Browsersitzung. Darunter die
  Tabs „Zu prüfen“ und „Ohne Treffer“.
- Bei 401 steht unter dem Feld „Der Schlüssel stimmt nicht“, der gespeicherte Schlüssel wird
  gelöscht und die Tabs verschwinden. Bei 503 steht dort „Der Admin-Zugang ist auf dem Server nicht
  eingerichtet (`ADMIN_KEY` fehlt)“. Das Feld bleibt bedienbar, damit es nach einem Neustart der API
  ohne Neuladen weitergeht.
- „Zu prüfen“ hat Filter für Kategorie und Konfidenz. Jeder Block zeigt oben die gescrapte Zeile
  mit Name, Preis und Link zur Aldi-Seite, darunter bis zu fünf Kandidaten mit Konfidenz und
  „Übernehmen“, am Ende „Keiner passt“. Größen und Nährwerte stehen in der Einheit der Zeile
  (g oder ml). Ein Kandidat ohne Namen heißt „Ohne Namen (Barcode)“, ein von Hand verknüpfter zeigt
  „von Hand“ statt der Konfidenz.
- Nur der beste Kandidat eines Blocks hat eine Checkbox. „Alle ab 90 % auswählen“ hakt die
  passenden auf der aktuellen Seite an (über 0,90, genau 90 % zählt nicht), „Auswahl bestätigen“
  schickt sie ab. Ein Filter oder Seitenwechsel entfernt die Haken. Danach steht da, was übernommen
  wurde und was nicht, mit Grund:

  | Ergebnis | Text |
  |---|---|
  | `REFUSED_NO_PACKAGE_SIZE` | Keine Packungsgröße, daraus lässt sich kein Preis machen |
  | `REFUSED_OFF_CODE_TAKEN` | Dieses Open-Food-Facts-Produkt gehört schon zu einem anderen Produkt |
  | `ALREADY_DECIDED` | Wurde schon entschieden |
  | `NOT_FOUND` | Zeile oder Kandidat gibt es nicht mehr |

- Eine 409 bei „Übernehmen“ hat dieselben zwei Gründe wie die ersten beiden Zeilen. Der Block zeigt
  den Text an und bleibt stehen, damit man einen anderen Kandidaten oder „Keiner passt“ wählen
  kann.
- Bilder erscheinen als Vorschau, wenn man mit der Maus über einen Namen fährt oder ihn mit der
  Tastatur auswählt.
- In „Ohne Treffer“ hat jede Zeile ein Feld für die Open-Food-Facts-URL und „Verknüpfen“. Fehler
  (400, 404, 409) stehen mit `title` und `detail` vom Server unter dem Feld. Feste Texte gibt es hier
  nicht, weil eine 404 zwei Gründe haben kann: kein Produkt zum Barcode oder die Zeile fehlt.

## Laden, leer, Fehler

- Beim ersten Laden steht „Lädt …“ da. Danach bleibt der alte Inhalt sichtbar, bis neue Daten
  da sind. Keine Ladekreisel über dem Inhalt.
- Leere Liste oder keine Treffer: ein Satz und eine passende Aktion, z. B. „Filter zurücksetzen“.
- API-Fehler zeigen `title` und `detail` aus dem `ProblemDetail` über dem Inhalt. Was schon
  da ist, bleibt bedienbar.
