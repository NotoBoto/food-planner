package de.foodplanner.infrastructure.product;

/** Produktseite bei Open Food Facts (§5.3), für Produktdetail und Review-Kandidaten an einer Stelle. */
public final class OffProductUrl {

    private static final String PREFIX = "https://world.openfoodfacts.org/product/";

    private OffProductUrl() {
    }

    public static String of(String offCode) {
        return PREFIX + offCode;
    }
}
