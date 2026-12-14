package de.foodplanner.api.admin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/**
 * Schützt {@code /api/v1/admin/**} mit dem Header {@code X-Admin-Key} (§5.3), ohne Spring Security. Ohne
 * konfigurierten Schlüssel antwortet jeder Admin-Endpunkt mit 503, ein fehlender oder falscher Header ergibt 401.
 *
 * <p>Verglichen werden die SHA-256-Werte beider Schlüssel mit {@link MessageDigest#isEqual}: Beide sind immer 32 Byte
 * lang, so verrät die Laufzeit weder Inhalt noch Länge des Schlüssels.
 *
 * <p>Der Filter läuft vor dem {@code DispatcherServlet}, der {@code ApiExceptionHandler} greift hier also nicht. 401 und
 * 503 schreibt der Filter deshalb selbst als {@code ProblemDetail} in derselben Form.
 */
class AdminKeyFilter extends OncePerRequestFilter {

    static final String HEADER = "X-Admin-Key";

    private final AdminProperties properties;
    private final JsonMapper jsonMapper;

    AdminKeyFilter(AdminProperties properties, JsonMapper jsonMapper) {
        this.properties = properties;
        this.jsonMapper = jsonMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!properties.configured()) {
            writeProblem(request, response, HttpStatus.SERVICE_UNAVAILABLE, "Admin-Zugang nicht eingerichtet",
                    "Auf dem Server ist kein Admin-Schlüssel gesetzt (ADMIN_KEY).");
            return;
        }
        String given = request.getHeader(HEADER);
        if (given == null || !MessageDigest.isEqual(sha256(given), sha256(properties.key()))) {
            // RFC 9110 verlangt bei 401 den Header WWW-Authenticate; das Schema nennt den erwarteten Header.
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, HEADER);
            writeProblem(request, response, HttpStatus.UNAUTHORIZED, "Nicht angemeldet",
                    "Der Admin-Schlüssel fehlt oder ist falsch.");
            return;
        }
        chain.doFilter(request, response);
    }

    private void writeProblem(HttpServletRequest request, HttpServletResponse response, HttpStatus status,
            String title, String detail) throws IOException {
        // Dieselben Felder, die Spring für ein ProblemDetail aus dem ApiExceptionHandler schreibt; type ist dort der
        // Standard about:blank und fehlt deshalb.
        Map<String, Object> problem = new LinkedHashMap<>();
        problem.put("title", title);
        problem.put("status", status.value());
        problem.put("detail", detail);
        problem.put("instance", request.getRequestURI());
        response.setStatus(status.value());
        // Ohne charset wie die übrigen Fehler; JSON ist immer UTF-8, und so schreibt Jackson in den Stream.
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        jsonMapper.writeValue(response.getOutputStream(), problem);
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 gehört zu jeder Java-Plattform", e);
        }
    }
}
