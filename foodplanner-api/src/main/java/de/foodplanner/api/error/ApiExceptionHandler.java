package de.foodplanner.api.error;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;

import de.foodplanner.application.error.ResourceConflictException;
import de.foodplanner.application.error.ResourceNotFoundException;

/**
 * Übersetzt Fehler in {@link ProblemDetail}-Antworten (§5, §5.1).
 * Die Validierung selbst liegt nie im Endpunktcode (§3.2), sondern im {@code @Validated}-Handler;
 * hier wird nur ihre Verletzung als 400 mit {@code errors} je Feld ausgegeben.
 */
@RestControllerAdvice
class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /** Deutsche Titel für die Standardfehler von Spring, die das Frontend direkt anzeigt (§7.4). */
    private static final Map<HttpStatus, String> GERMAN_TITLES = Map.of(
            HttpStatus.NOT_FOUND, "Nicht gefunden",
            HttpStatus.METHOD_NOT_ALLOWED, "Methode nicht erlaubt",
            HttpStatus.NOT_ACCEPTABLE, "Format nicht verfügbar",
            HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Format nicht unterstützt");

    private static final Map<HttpStatus, String> GERMAN_DETAILS = Map.of(
            HttpStatus.NOT_FOUND, "Diese Adresse gibt es nicht.",
            HttpStatus.METHOD_NOT_ALLOWED, "Diese Methode wird für die Adresse nicht unterstützt.",
            HttpStatus.NOT_ACCEPTABLE, "Das gewünschte Antwortformat wird nicht angeboten.",
            HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Das Format der Anfrage wird nicht unterstützt. Erwartet wird JSON.");

    /**
     * Nur Verletzungen an Methodenparametern sind Fehler der Anfrage. Eine Verletzung am Rückgabewert oder an einem
     * Objekt, das der Server selbst gebaut hat, ist ein Serverfehler und endet als 500.
     */
    @ExceptionHandler(ConstraintViolationException.class)
    ProblemDetail constraintViolation(ConstraintViolationException exception) {
        if (exception.getConstraintViolations().isEmpty()
                || !exception.getConstraintViolations().stream()
                .allMatch(violation -> isParameterViolation(violation.getPropertyPath()))) {
            return internalError(exception);
        }
        Map<String, List<String>> messages = new TreeMap<>();
        for (ConstraintViolation<?> violation : exception.getConstraintViolations()) {
            messages.computeIfAbsent(lastNode(violation.getPropertyPath()), key -> new ArrayList<>())
                    .add(violation.getMessage());
        }
        return badRequestWithErrors(messages);
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    ProblemDetail resourceNotFound(ResourceNotFoundException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND, exception.getMessage());
        problem.setTitle("Ressource nicht gefunden");
        return problem;
    }

    @ExceptionHandler(ResourceConflictException.class)
    ProblemDetail resourceConflict(ResourceConflictException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT, exception.getMessage());
        problem.setTitle("Konflikt mit bestehender Ressource");
        if (exception.getReason() != null) {
            problem.setProperty("reason", exception.getReason());
        }
        return problem;
    }

    // @Valid auf @RequestBody (Feldfehler + globale Klassenfehler)
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail methodArgumentNotValid(MethodArgumentNotValidException exception) {
        Map<String, List<String>> messages = new TreeMap<>();
        for (FieldError error : exception.getBindingResult().getFieldErrors()) {
            String message = error.isBindingFailure() ? "Ungültiger Wert." : error.getDefaultMessage();
            messages.computeIfAbsent(error.getField(), key -> new ArrayList<>()).add(message);
        }
        for (ObjectError error : exception.getBindingResult().getGlobalErrors()) {
            messages.computeIfAbsent("body", key -> new ArrayList<>())
                    .add(error.getDefaultMessage());
        }
        return badRequestWithErrors(messages);
    }

    // Falscher Datentyp in Pfad- oder Query-Parametern (z. B. "abc" statt Zahl)
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ProblemDetail typeMismatch(MethodArgumentTypeMismatchException exception) {
        return badRequestWithErrors(Map.of(exception.getName(), List.of("Ungültiger Wert.")));
    }

    // Pflichtparameter fehlt
    @ExceptionHandler(MissingServletRequestParameterException.class)
    ProblemDetail missingParameter(MissingServletRequestParameterException exception) {
        return badRequestWithErrors(Map.of(exception.getParameterName(), List.of("Pflichtangabe fehlt.")));
    }

    // Unlesbares/kaputtes JSON im Body
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail notReadable(HttpMessageNotReadableException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, "Der Anfragekörper ist ungültig oder fehlt.");
        problem.setTitle("Ungültige Anfrage");
        return problem;
    }

    /**
     * Auffangnetz: Spring-eigene Fehler (405, 415, 404 für unbekannte URLs ...) behalten Status und Header
     * (z. B. {@code Allow}); ihre englischen Standardtexte werden durch deutsche ersetzt. Eigene Titel, etwa der 404
     * für ein unbekanntes Produkt, bleiben unverändert. Alles andere wird ein 500 ohne interne Details.
     */
    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> unexpected(Exception exception) {
        if (exception instanceof ErrorResponse errorResponse) {
            ProblemDetail body = errorResponse.getBody();
            HttpStatus status = HttpStatus.resolve(body.getStatus());
            if (status != null && status.getReasonPhrase().equals(body.getTitle())) {
                body.setTitle(GERMAN_TITLES.getOrDefault(status, "Fehler"));
                body.setDetail(GERMAN_DETAILS.getOrDefault(status, "Die Anfrage konnte nicht verarbeitet werden."));
            }
            return ResponseEntity.status(errorResponse.getStatusCode())
                    .headers(errorResponse.getHeaders())
                    .body(body);
        }
        return ResponseEntity.internalServerError().body(internalError(exception));
    }

    private static ProblemDetail internalError(Exception exception) {
        log.error("Unerwarteter Fehler", exception);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "Es ist ein unerwarteter Fehler aufgetreten. Bitte versuche es später erneut.");
        problem.setTitle("Interner Fehler");
        return problem;
    }

    private static ProblemDetail badRequestWithErrors(Map<String, List<String>> messages) {
        Map<String, String> errors = new TreeMap<>();
        messages.forEach((field, list) -> errors.put(field, String.join("; ", list.stream().sorted().toList())));

        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, "Die Anfrage enthält ungültige Werte.");
        problem.setTitle("Ungültige Anfrage");
        problem.setProperty("errors", errors);
        return problem;
    }

    private static boolean isParameterViolation(Path path) {
        for (Path.Node node : path) {
            if (node.getKind() == ElementKind.PARAMETER) {
                return true;
            }
        }
        return false;
    }

    /**
     * Schlüssel ist der Name des letzten benannten Knotens, z. B. {@code pageSize} aus {@code handle.query.pageSize}.
     * Bean-Knoten einer klassenweiten Prüfung haben keinen Namen; dann zählt der Knoten davor, etwa {@code query}.
     */
    private static String lastNode(Path path) {
        String name = "";
        for (Path.Node node : path) {
            if (node.getName() != null) {
                name = node.getName();
            }
        }
        return name;
    }
}
