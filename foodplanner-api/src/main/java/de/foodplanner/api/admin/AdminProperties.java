package de.foodplanner.api.admin;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Schlüssel für die Admin-Endpunkte (§5.3), in Docker über {@code ADMIN_KEY}.
 *
 * @param key ohne Leerzeichen am Rand gespeichert, denn die gehören laut RFC 9110 §5.5 nicht zum Header-Wert und
 *            ließen sich nie schicken. {@code null} oder leer heißt „nicht konfiguriert"; dann antwortet jeder
 *            Admin-Endpunkt mit 503
 */
@ConfigurationProperties(prefix = "admin")
record AdminProperties(@Nullable String key) {

    AdminProperties {
        key = key == null ? null : key.strip();
    }

    boolean configured() {
        return key != null && !key.isEmpty();
    }
}
