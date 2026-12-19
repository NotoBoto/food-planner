package de.foodplanner.application.review.unmatched;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.validation.beanvalidation.MethodValidationPostProcessor;

import de.foodplanner.application.review.FakeReviewRepository;
import jakarta.validation.ConstraintViolationException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GetUnmatchedRowsHandlerMethodValidationTest {

    private AnnotationConfigApplicationContext context;
    private FakeReviewRepository repository;
    private GetUnmatchedRowsHandler handler;

    @BeforeEach
    void setUp() {
        repository = new FakeReviewRepository();
        context = new AnnotationConfigApplicationContext();
        context.registerBean(LocalValidatorFactoryBean.class);
        context.registerBean(MethodValidationPostProcessor.class, MethodValidationPostProcessor::new);
        context.registerBean(FakeReviewRepository.class, () -> repository);
        context.registerBean(GetUnmatchedRowsHandler.class);
        context.refresh();
        handler = context.getBean(GetUnmatchedRowsHandler.class);
    }

    @AfterEach
    void tearDown() {
        context.close();
    }

    @Test
    void invalidQueryIsRejectedBeforeThePortIsCalled() {
        assertThatThrownBy(() -> handler.handle(new GetUnmatchedRowsQuery(0, 20)))
                .isInstanceOfSatisfying(ConstraintViolationException.class, e -> assertThat(e.getConstraintViolations())
                        .singleElement()
                        .satisfies(v -> assertThat(v.getPropertyPath().toString()).endsWith("page")));
        assertThat(repository.calls).isZero();
    }
}
