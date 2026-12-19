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
 * <p>{@code sellingSize} hat Vorrang, wenn die angegebene Größe mit dem auf ganze Cent gerundeten Grundpreis
 * vereinbar ist; sonst gilt das Preispaar als genauer. Danach folgen {@code sellingSize} und die Größe im gescrapten
 * Namen. Eine Größe außerhalb von {@value #MIN_GRAMS}…{@value #MAX_GRAMS} g wird verworfen und die nächste Quelle
 * versucht.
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
        Optional<ParsedSize> parsedSellingSize = parseLastSize(sellingSize);
        Optional<Integer> plausibleSellingSize = parsedSellingSize.flatMap(size -> plausible(size.grams()));
        if (parsedSellingSize.isPresent()
                && plausibleSellingSize.isPresent()
                && matchesRoundedPrice(amountCents, comparisonCents, comparisonUnit, parsedSellingSize.get().grams())) {
            return plausibleSellingSize;
        }
        return fromPricePair(amountCents, comparisonCents, comparisonUnit)
                .or(() -> plausibleSellingSize)
                .or(() -> fromText(name));
    }

    /**
     * {@code Betrag / Vergleich × 1000}, wenn die Vergleichseinheit {@code 1 kg} oder {@code 1 l} ist. Gerechnet in
     * {@code BigDecimal}, gerundet auf ganze Gramm ({@code HALF_UP}).
     */
    public static Optional<Integer> fromPricePair(Long amountCents, Long comparisonCents, String comparisonUnit) {
        if (amountCents == null || comparisonCents == null || amountCents <= 0 || comparisonCents <= 0) {
            return Optional.empty();
        }
        String unit = ProductText.normalize(comparisonUnit);
        if (!unit.equals("1 kg") && !unit.equals("1 l")) {
            return Optional.empty();
        }
        BigDecimal grams = BigDecimal.valueOf(amountCents)
                .multiply(THOUSAND)
                .divide(BigDecimal.valueOf(comparisonCents), MathContext.DECIMAL128);
        return plausible(grams);
    }

    /**
     * Die letzte Größenangabe im Text, z. B. {@code 400 g}, {@code 2,025 kg}, {@code 1 l} oder {@code 6 x 1,5 l}.
     * Die letzte, weil Namen die Packungsgröße am Ende tragen ({@code Vollmilch 3,5 % 1 l}).
     * Zugaben hinter einem {@code +} zählen nicht: {@code Kaffee 500 g + 50 g gratis} ist 500 g.
     */
    public static Optional<Integer> fromText(String text) {
        return parseLastSize(text).flatMap(size -> plausible(size.grams()));
    }

    static Optional<Unit> unitFromText(String text) {
        return parseLastSize(text)
                .filter(size -> plausible(size.grams()).isPresent())
                .map(ParsedSize::unit);
    }

    private static Optional<ParsedSize> parseLastSize(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        Matcher matcher = SIZE.matcher(withoutExtras(ProductText.plainSpaces(text)));
        ParsedSize last = null;
        while (matcher.find()) {
            ParsedSize size = parseSize(matcher);
            if (size != null) {
                last = size;
            }
        }
        return Optional.ofNullable(last);
    }

    /** Schneidet Zugaben ab: alles ab dem ersten {@code +}. */
    private static String withoutExtras(String text) {
        int plus = text.indexOf('+');
        return plus < 0 ? text : text.substring(0, plus);
    }

    private static ParsedSize parseSize(Matcher matcher) {
        BigDecimal amount;
        try {
            amount = GermanNumberParser.parse(matcher.group(2));
        } catch (NumberParseException e) {
            return null;
        }
        String unit = matcher.group(3).toLowerCase(Locale.ROOT);
        Unit productUnit = unit.equals("ml") || unit.equals("l") ? Unit.ML : Unit.G;
        if (unit.equals("kg") || unit.equals("l")) {
            amount = amount.multiply(THOUSAND);
        }
        if (matcher.group(1) != null) {
            amount = amount.multiply(new BigDecimal(matcher.group(1)));
        }
        return new ParsedSize(amount, productUnit);
    }

    private static boolean matchesRoundedPrice(Long amountCents, Long comparisonCents, String comparisonUnit,
            BigDecimal grams) {
        if (amountCents == null || comparisonCents == null || amountCents <= 0 || comparisonCents <= 0) {
            return false;
        }
        String unit = ProductText.normalize(comparisonUnit);
        if (!unit.equals("1 kg") && !unit.equals("1 l")) {
            return false;
        }
        BigDecimal amount = BigDecimal.valueOf(amountCents).multiply(THOUSAND);
        BigDecimal comparison = BigDecimal.valueOf(comparisonCents);
        BigDecimal halfCent = new BigDecimal("0.5");
        BigDecimal minimumGrams = amount.divide(comparison.add(halfCent), MathContext.DECIMAL128);
        BigDecimal maximumGrams = amount.divide(comparison.subtract(halfCent), MathContext.DECIMAL128);
        return grams.compareTo(minimumGrams) >= 0 && grams.compareTo(maximumGrams) <= 0;
    }

    /** Grenzen am ungerundeten Wert, damit 0,5 g nicht über die Rundung zu 1 g wird; danach ganze Gramm, HALF_UP. */
    private static Optional<Integer> plausible(BigDecimal grams) {
        if (grams.compareTo(BigDecimal.valueOf(MIN_GRAMS)) < 0 || grams.compareTo(BigDecimal.valueOf(MAX_GRAMS)) > 0) {
            return Optional.empty();
        }
        return Optional.of(grams.setScale(0, RoundingMode.HALF_UP).intValueExact());
    }

    private record ParsedSize(BigDecimal grams, Unit unit) {
    }
}
