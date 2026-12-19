package de.foodplanner.domain.product;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.foodplanner.domain.GermanNumberParser;
import de.foodplanner.domain.NumberParseException;

/**
 * Packungsgröße in ganzen Gramm (§6.1). Milliliter zählen als Gramm, Liter als Kilogramm; die tatsächliche Einheit
 * steht in {@link Unit} und geht hier nicht ein (§4.4).
 *
 * <p>Quellen, genaueste zuerst: {@code sellingSize}, wenn sie zum Preispaar passt; sonst das Preispaar; ohne
 * Preispaar {@code sellingSize}, dann die Größe im gescrapten Namen. Eine Größe außerhalb von
 * {@value #MIN_GRAMS}…{@value #MAX_GRAMS} g wird verworfen und die nächste Quelle versucht.
 *
 * <p>Zum Preispaar passt {@code sellingSize}, wenn sie im Rundungsintervall
 * {@code Betrag × 1000 / (Vergleich + 0,5)} … {@code Betrag × 1000 / (Vergleich − 0,5)} liegt, untere Grenze
 * ausgeschlossen, obere eingeschlossen: Aldi rundet den Grundpreis auf ganze Cent, die Rückrechnung landet daher oft
 * knapp neben der Angabe der Seite (399 statt 400 g).
 */
public final class PackageSize {

    public static final int MIN_GRAMS = 1;
    public static final int MAX_GRAMS = 50_000;

    private static final BigDecimal THOUSAND = BigDecimal.valueOf(1000);

    /**
     * Menge mit Einheit, optional mit Stückzahl davor ({@code 6 x 1,5 l}). Die Zahl ist deutsch formatiert und darf
     * nicht Teil eines längeren Worts oder einer längeren Zahl sein.
     */
    private static final Pattern SIZE = Pattern.compile(
            "(?<![\\p{L}\\d.,])"
                    + "(?:(\\d+)\\s*[x×]\\s*)?"
                    + "(\\d{1,3}(?:\\.\\d{3})+(?:,\\d+)?|\\d+(?:,\\d+)?)"
                    + "\\s*(kg|g|ml|l)"
                    + "(?![\\p{L}\\d])",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private PackageSize() {
    }

    /**
     * Wendet die Quellen in fester Reihenfolge an und liefert die erste plausible Größe.
     *
     * @param amountCents     Packungspreis des Preispaars in Cent, oder {@code null}
     * @param comparisonCents Vergleichspreis des Preispaars in Cent, oder {@code null}
     * @param comparisonUnit  Vergleichseinheit wie {@code 1 kg} oder {@code 1 l}, oder {@code null}
     * @param sellingSize     {@code sellingSize} der Seite wie {@code 400 g}, oder {@code null}
     * @param name            gescrapter Name, oder {@code null}
     * @return Gramm, leer wenn keine Quelle eine plausible Größe liefert
     */
    public static Optional<Integer> resolve(Long amountCents, Long comparisonCents, String comparisonUnit,
            String sellingSize, String name) {
        Optional<Integer> pricePair = fromPricePair(amountCents, comparisonCents, comparisonUnit);
        if (pricePair.isPresent()) {
            return lastSize(sellingSize)
                    .filter(size -> withinRounding(size.grams(), amountCents, comparisonCents))
                    .flatMap(size -> plausible(size.grams()))
                    .or(() -> pricePair);
        }
        return fromText(sellingSize).or(() -> fromText(name));
    }

    /**
     * {@code Betrag / Vergleich × 1000}, wenn die Vergleichseinheit {@code 1 kg} oder {@code 1 l} ist. Gerechnet in
     * {@code BigDecimal}, gerundet auf ganze Gramm ({@code HALF_UP}).
     */
    public static Optional<Integer> fromPricePair(Long amountCents, Long comparisonCents, String comparisonUnit) {
        if (!usablePricePair(amountCents, comparisonCents, comparisonUnit)) {
            return Optional.empty();
        }
        BigDecimal grams = BigDecimal.valueOf(amountCents)
                .multiply(THOUSAND)
                .divide(BigDecimal.valueOf(comparisonCents), MathContext.DECIMAL128);
        return plausible(grams);
    }

    /** Ein Preispaar mit positivem Betrag und Vergleich und der Vergleichseinheit {@code 1 kg} oder {@code 1 l}. */
    private static boolean usablePricePair(Long amountCents, Long comparisonCents, String comparisonUnit) {
        if (amountCents == null || comparisonCents == null || amountCents <= 0 || comparisonCents <= 0) {
            return false;
        }
        String unit = ProductText.normalize(comparisonUnit);
        return unit.equals("1 kg") || unit.equals("1 l");
    }

    /**
     * Ob {@code grams} zum Preispaar passt: {@code Betrag × 1000 / (Vergleich + 0,5) < grams ≤
     * Betrag × 1000 / (Vergleich − 0,5)}, also jede Größe, deren kaufmännisch ({@code HALF_UP}) auf ganze Cent
     * gerundeter Grundpreis der angezeigte ist. Die obere Grenze gehört dazu, weil ein Grundpreis von genau
     * {@code Vergleich − 0,5} auf {@code Vergleich} aufgerundet wird; die untere nicht, weil {@code Vergleich + 0,5}
     * auf {@code Vergleich + 1} aufgerundet würde. Geprüft wird über die gleichwertige Form
     * {@code (Vergleich − 0,5) × grams ≤ Betrag × 1000 < (Vergleich + 0,5) × grams}, ohne Division.
     */
    private static boolean withinRounding(BigDecimal grams, long amountCents, long comparisonCents) {
        BigDecimal amount = BigDecimal.valueOf(amountCents).multiply(THOUSAND);
        BigDecimal half = new BigDecimal("0.5");
        BigDecimal comparison = BigDecimal.valueOf(comparisonCents);
        return comparison.subtract(half).multiply(grams).compareTo(amount) <= 0
                && comparison.add(half).multiply(grams).compareTo(amount) > 0;
    }

    /**
     * Die letzte Größenangabe im Text, z. B. {@code 400 g}, {@code 2,025 kg}, {@code 1 l} oder {@code 6 x 1,5 l}.
     * Die letzte, weil Namen die Packungsgröße am Ende tragen ({@code Vollmilch 3,5 % 1 l}).
     * Zugaben hinter einem {@code +} zählen nicht: {@code Kaffee 500 g + 50 g gratis} ist 500 g.
     */
    public static Optional<Integer> fromText(String text) {
        return lastSize(text).flatMap(size -> plausible(size.grams()));
    }

    /**
     * Einheit der Größe, die {@link #fromText} liest: {@code ML} bei {@code ml} oder {@code l}, {@code G} bei
     * {@code g} oder {@code kg}. Leer, wenn der Text keine plausible Größe enthält.
     */
    static Optional<Unit> unitFromText(String text) {
        return lastSize(text)
                .filter(size -> plausible(size.grams()).isPresent())
                .map(size -> size.volume() ? Unit.ML : Unit.G);
    }

    /** Die letzte Größenangabe im Text, ungerundet, ohne Zugaben hinter einem {@code +}. */
    private static Optional<Size> lastSize(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        Matcher matcher = SIZE.matcher(withoutExtras(ProductText.plainSpaces(text)));
        Size last = null;
        while (matcher.find()) {
            BigDecimal grams = toGrams(matcher);
            if (grams != null) {
                String unit = matcher.group(3).toLowerCase(Locale.ROOT);
                last = new Size(grams, unit.equals("ml") || unit.equals("l"));
            }
        }
        return Optional.ofNullable(last);
    }

    /** Eine gelesene Größe: Menge in Gramm bzw. Millilitern, ungerundet, und ob sie in {@code ml}/{@code l} stand. */
    private record Size(BigDecimal grams, boolean volume) {
    }

    /** Schneidet Zugaben ab: alles ab dem ersten {@code +}. */
    private static String withoutExtras(String text) {
        int plus = text.indexOf('+');
        return plus < 0 ? text : text.substring(0, plus);
    }

    private static BigDecimal toGrams(Matcher matcher) {
        BigDecimal amount;
        try {
            amount = GermanNumberParser.parse(matcher.group(2));
        } catch (NumberParseException e) {
            return null;
        }
        String unit = matcher.group(3).toLowerCase(Locale.ROOT);
        if (unit.equals("kg") || unit.equals("l")) {
            amount = amount.multiply(THOUSAND);
        }
        if (matcher.group(1) != null) {
            amount = amount.multiply(new BigDecimal(matcher.group(1)));
        }
        return amount;
    }

    /** Grenzen am ungerundeten Wert, damit 0,5 g nicht über die Rundung zu 1 g wird; danach ganze Gramm, HALF_UP. */
    private static Optional<Integer> plausible(BigDecimal grams) {
        if (grams.compareTo(BigDecimal.valueOf(MIN_GRAMS)) < 0 || grams.compareTo(BigDecimal.valueOf(MAX_GRAMS)) > 0) {
            return Optional.empty();
        }
        return Optional.of(grams.setScale(0, RoundingMode.HALF_UP).intValueExact());
    }
}
