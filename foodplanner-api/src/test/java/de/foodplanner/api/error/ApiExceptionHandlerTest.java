package de.foodplanner.api.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;

import de.foodplanner.application.error.ResourceConflictException;
import de.foodplanner.application.error.ResourceNotFoundException;

/** Welche Verletzungen als 400 gelten und unter welchem Schlüssel sie stehen (§5, §5.1). */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void parameterViolationIs400KeyedByLastNode() {
        ProblemDetail problem = handler.constraintViolation(exception(violation("muss zwischen 1 und 100 liegen",
                node("handle", ElementKind.METHOD), node("query", ElementKind.PARAMETER),
                node("pageSize", ElementKind.PROPERTY))));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(errors(problem)).containsExactly(Map.entry("pageSize", "muss zwischen 1 und 100 liegen"));
    }

    @Test
    void unnamedBeanNodeFallsBackToPrecedingName() {
        ProblemDetail problem = handler.constraintViolation(exception(violation("ungültig",
                node("handle", ElementKind.METHOD), node("query", ElementKind.PARAMETER),
                node(null, ElementKind.BEAN))));

        assertThat(errors(problem)).containsExactly(Map.entry("query", "ungültig"));
    }

    @Test
    void returnValueViolationIs500WithoutDetails() {
        ConstraintViolationException exception = exception(violation("darf nicht null sein",
                node("handle", ElementKind.METHOD), node("<return value>", ElementKind.RETURN_VALUE)));

        ProblemDetail problem = handler.constraintViolation(exception);

        assertThat(problem.getStatus()).isEqualTo(500);
        assertThat(problem.getDetail()).doesNotContain("darf nicht null sein");
    }

    @Test
    void beanViolationWithoutParameterIs500WithoutDetails() {
        ConstraintViolationException exception = exception(violation("darf nicht leer sein",
                node("name", ElementKind.PROPERTY)));

        ProblemDetail problem = handler.constraintViolation(exception);

        assertThat(problem.getStatus()).isEqualTo(500);
        assertThat(problem.getDetail()).doesNotContain("darf nicht leer sein");
    }

    @Test
    void resourceNotFoundIs404() {
        ProblemDetail problem = handler.resourceNotFound(
                new ResourceNotFoundException("Produkt 42 gibt es nicht."));

        assertThat(problem.getStatus()).isEqualTo(404);
        assertThat(problem.getTitle()).isEqualTo("Ressource nicht gefunden");
        assertThat(problem.getDetail()).isEqualTo("Produkt 42 gibt es nicht.");
        assertThat(problem.getProperties()).isNullOrEmpty();
    }

    @Test
    void resourceConflictIs409() {
        ProblemDetail problem = handler.resourceConflict(
                new ResourceConflictException("Der Artikel hat keine Packungsgröße."));

        assertThat(problem.getStatus()).isEqualTo(409);
        assertThat(problem.getTitle()).isEqualTo("Konflikt mit bestehender Ressource");
        assertThat(problem.getDetail()).isEqualTo("Der Artikel hat keine Packungsgröße.");
        assertThat(problem.getProperties()).isNullOrEmpty();
    }

    @Test
    void resourceConflictWithReasonExposesIt() {
        ProblemDetail problem = handler.resourceConflict(
                new ResourceConflictException("Der Artikel hat keine Packungsgröße.", "REFUSED_NO_PACKAGE_SIZE"));

        assertThat(problem.getStatus()).isEqualTo(409);
        assertThat(Objects.requireNonNull(problem.getProperties()))
                .containsEntry("reason", "REFUSED_NO_PACKAGE_SIZE");
    }

    @Test
    void methodArgumentNotValidCollectsFieldAndGlobalErrors() {
        BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(new Object(), "query");
        bindingResult.addError(new FieldError("query", "title", "darf nicht leer sein"));
        bindingResult.addError(new FieldError("query", "title", "muss mindestens 3 Zeichen haben"));
        bindingResult.addError(new ObjectError("query", "Startdatum muss vor Enddatum liegen"));

        MethodArgumentNotValidException exception = new MethodArgumentNotValidException(
                mock(MethodParameter.class), bindingResult);

        ProblemDetail problem = handler.methodArgumentNotValid(exception);

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(errors(problem)).containsExactly(
                Map.entry("body", "Startdatum muss vor Enddatum liegen"),
                Map.entry("title", "darf nicht leer sein; muss mindestens 3 Zeichen haben"));
    }

    @Test
    void bindingFailureGetsReadableMessageInsteadOfSpringText() {
        BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(new Object(), "query");
        bindingResult.addError(new FieldError("query", "pageSize", "abc", true,
                new String[] {"typeMismatch"}, null, "Failed to convert property value"));

        ProblemDetail problem = handler.methodArgumentNotValid(
                new MethodArgumentNotValidException(mock(MethodParameter.class), bindingResult));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(errors(problem).get("pageSize")).isEqualTo("Ungültiger Wert.");
    }

    @Test
    void typeMismatchIs400KeyedByParameterName() {
        MethodArgumentTypeMismatchException exception = new MethodArgumentTypeMismatchException(
                "abc", Long.class, "productId", mock(MethodParameter.class),
                new IllegalArgumentException("For input string: \"abc\""));

        ProblemDetail problem = handler.typeMismatch(exception);

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(errors(problem)).containsExactly(Map.entry("productId", "Ungültiger Wert."));
    }

    @Test
    void missingParameterIs400KeyedByParameterName() {
        ProblemDetail problem = handler.missingParameter(
                new MissingServletRequestParameterException("q", "String"));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(errors(problem)).containsExactly(Map.entry("q", "Pflichtangabe fehlt."));
    }

    @Test
    void notReadableBodyIs400WithoutErrorsProperty() {
        HttpMessageNotReadableException exception = new HttpMessageNotReadableException(
                "JSON parse error", mock(HttpInputMessage.class));

        ProblemDetail problem = handler.notReadable(exception);

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getTitle()).isEqualTo("Ungültige Anfrage");
        assertThat(problem.getDetail()).isEqualTo("Der Anfragekörper ist ungültig oder fehlt.");
        assertThat(problem.getProperties()).isNullOrEmpty();
    }

    @Test
    void unexpectedExceptionIs500WithoutInternals() {
        ResponseEntity<ProblemDetail> response = handler.unexpected(new IllegalStateException("geheimes Detail"));

        assertThat(response.getStatusCode().value()).isEqualTo(500);
        ProblemDetail body = Objects.requireNonNull(response.getBody());
        assertThat(body.getTitle()).isEqualTo("Interner Fehler");
        assertThat(body.getDetail()).doesNotContain("geheim");
    }

    @Test
    void wrongMethodKeepsStatusAndAllowHeaderWithGermanText() {
        ResponseEntity<ProblemDetail> response = handler.unexpected(
                new HttpRequestMethodNotSupportedException("POST", List.of("GET")));

        assertThat(response.getStatusCode().value()).isEqualTo(405);
        assertThat(response.getHeaders().getAllow()).containsExactly(HttpMethod.GET);
        ProblemDetail body = Objects.requireNonNull(response.getBody());
        assertThat(body.getTitle()).isEqualTo("Methode nicht erlaubt");
        assertThat(body.getDetail()).doesNotContain("not supported");
    }

    @Test
    void unsupportedMediaTypeKeepsStatusAndAcceptHeaderWithGermanText() {
        ResponseEntity<ProblemDetail> response = handler.unexpected(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)));

        assertThat(response.getStatusCode().value()).isEqualTo(415);
        assertThat(response.getHeaders().getAccept()).containsExactly(MediaType.APPLICATION_JSON);
        assertThat(Objects.requireNonNull(response.getBody()).getTitle()).isEqualTo("Format nicht unterstützt");
    }

    @Test
    void ownTitleOfAnErrorResponseIsKept() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Produkt 42 gibt es nicht.");
        problem.setTitle("Produkt nicht gefunden");

        ResponseEntity<ProblemDetail> response = handler.unexpected(
                new ErrorResponseException(HttpStatus.NOT_FOUND, problem, null));

        assertThat(response.getStatusCode().value()).isEqualTo(404);
        ProblemDetail body = Objects.requireNonNull(response.getBody());
        assertThat(body.getTitle()).isEqualTo("Produkt nicht gefunden");
        assertThat(body.getDetail()).isEqualTo("Produkt 42 gibt es nicht.");
    }

    @Test
    void springDefaultNotFoundGetsGermanText() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "No static resource x.");
        problem.setTitle("Not Found");

        ResponseEntity<ProblemDetail> response = handler.unexpected(
                new ErrorResponseException(HttpStatus.NOT_FOUND, problem, null));

        ProblemDetail body = Objects.requireNonNull(response.getBody());
        assertThat(body.getTitle()).isEqualTo("Nicht gefunden");
        assertThat(body.getDetail()).isEqualTo("Diese Adresse gibt es nicht.");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> errors(ProblemDetail problem) {
        return (Map<String, String>) Objects.requireNonNull(problem.getProperties()).get("errors");
    }

    private static ConstraintViolationException exception(ConstraintViolation<?> violation) {
        return new ConstraintViolationException(Set.of(violation));
    }

    private static ConstraintViolation<?> violation(String message, Path.Node... nodes) {
        Path path = mock(Path.class);
        List<Path.Node> list = Arrays.asList(nodes);
        when(path.iterator()).thenAnswer(invocation -> list.iterator());
        ConstraintViolation<?> violation = mock(ConstraintViolation.class);
        when(violation.getPropertyPath()).thenReturn(path);
        when(violation.getMessage()).thenReturn(message);
        return violation;
    }

    private static Path.Node node(String name, ElementKind kind) {
        Path.Node node = mock(Path.Node.class);
        when(node.getName()).thenReturn(name);
        when(node.getKind()).thenReturn(kind);
        return node;
    }
}
