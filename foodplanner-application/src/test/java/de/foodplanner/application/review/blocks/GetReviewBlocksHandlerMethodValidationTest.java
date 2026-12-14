package de.foodplanner.application.review.blocks;

import java.math.BigDecimal;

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

class GetReviewBlocksHandlerMethodValidationTest {

    private AnnotationConfigApplicationContext context;
    private FakeReviewRepository repository;
    private GetReviewBlocksHandler handler;

    @BeforeEach
    void setUp() {
        repository = new FakeReviewRepository();
        context = new AnnotationConfigApplicationContext();
        context.registerBean(LocalValidatorFactoryBean.class);
        context.registerBean(MethodValidationPostProcessor.class, MethodValidationPostProcessor::new);
        context.registerBean(FakeReviewRepository.class, () -> repository);
        context.registerBean(GetReviewBlocksHandler.class);
        context.refresh();
        handler = context.getBean(GetReviewBlocksHandler.class);
    }

    @AfterEach
    void tearDown() {
        context.close();
    }

    @Test
    void invalidQueryIsRejectedBeforeThePortIsCalled() {
        GetReviewBlocksQuery invalid = new GetReviewBlocksQuery(null, new BigDecimal("1.5"), 1, 20);

        assertThatThrownBy(() -> handler.handle(invalid))
                .isInstanceOfSatisfying(ConstraintViolationException.class, e -> assertThat(e.getConstraintViolations())
                        .singleElement()
                        .satisfies(v -> assertThat(v.getPropertyPath().toString()).endsWith("minConfidence")));
        assertThat(repository.calls).isZero();
    }

    @Test
    void validQueryReachesPort() {
        handler.handle(new GetReviewBlocksQuery(null, new BigDecimal("0.9"), 1, 20));

        assertThat(repository.calls).isEqualTo(1);
    }
}
