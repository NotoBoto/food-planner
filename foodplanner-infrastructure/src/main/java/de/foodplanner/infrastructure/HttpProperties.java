package de.foodplanner.infrastructure;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * {@code User-Agent} für Aldi und Open Food Facts (§6). API und Ingestion starten nur, wenn er eine echte
 * Kontaktadresse enthält: eine E-Mail-Adresse oder eine {@code http(s)}-URL des Projekts, beide nicht auf einer
 * Platzhalter-Domain.
 */
@Validated
@ConfigurationProperties(prefix = "http")
public record HttpProperties(@NotBlank String userAgent) {

    /** Domain mit TLD oder {@code localhost}; {@code localhost} wird gefunden, damit es als Platzhalter auffällt. */
    private static final String DOMAIN = "([a-z0-9.-]+\\.[a-z]{2,}|localhost)\\b";
    private static final Pattern EMAIL = Pattern.compile("[\\w.%+\\-]+@" + DOMAIN, Pattern.CASE_INSENSITIVE);
    private static final Pattern URL = Pattern.compile("https?://" + DOMAIN, Pattern.CASE_INSENSITIVE);

    @AssertTrue(message = "http.user-agent muss eine echte Kontaktadresse enthalten (E-Mail oder Projekt-URL), "
            + "keine Platzhalteradresse")
    public boolean isContactAddressValid() {
        if (userAgent == null) {
            return false;
        }
        boolean found = false;
        for (Pattern pattern : new Pattern[] {EMAIL, URL}) {
            Matcher matcher = pattern.matcher(userAgent);
            while (matcher.find()) {
                if (isPlaceholder(matcher.group(1).toLowerCase(Locale.ROOT))) {
                    return false;
                }
                found = true;
            }
        }
        return found;
    }

    private static boolean isPlaceholder(String domain) {
        return domain.equals("localhost")
                || domain.endsWith(".localhost")
                || domain.endsWith(".invalid")
                || domain.endsWith(".test")
                || domain.endsWith(".example")
                || domain.startsWith("example.")
                || domain.contains(".example.")
                || domain.startsWith("deine-domain.")
                || domain.contains(".deine-domain.");
    }
}
