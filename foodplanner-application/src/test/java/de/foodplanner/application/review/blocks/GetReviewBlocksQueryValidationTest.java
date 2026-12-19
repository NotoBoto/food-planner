package de.foodplanner.application.review.blocks;

import java.math.BigDecimal;
import java.util.Set;

import org.junit.jupiter.api.Test;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;

import static org.assertj.core.api.Assertions.assertThat;

class GetReviewBlocksQueryValidationTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private Set<ConstraintViolation<GetReviewBlocksQuery>> validate(String minConfidence, int page, int pageSize) {
        BigDecimal confidence = minConfidence == null ? null : new BigDecimal(minConfidence);
        return validator.validate(new GetReviewBlocksQuery(null, confidence, page, pageSize));
    }

    private void assertViolation(Set<ConstraintViolation<GetReviewBlocksQuery>> violations, String path,
            String message) {
        assertThat(violations).hasSize(1);
        ConstraintViolation<GetReviewBlocksQuery> v = violations.iterator().next();
        assertThat(v.getPropertyPath().toString()).isEqualTo(path);
        assertThat(v.getMessage()).isEqualTo(message);
    }

    @Test
    void validQueryHasNoViolations() {
        assertThat(validate(null, 1, 20)).isEmpty();
    }

    @Test
    void minConfidenceBounds() {
        assertViolation(validate("-0.01", 1, 20), "minConfidence", "muss zwischen 0 und 1 liegen");
        assertViolation(validate("1.01", 1, 20), "minConfidence", "muss zwischen 0 und 1 liegen");
        assertThat(validate("0", 1, 20)).isEmpty();
        assertThat(validate("1", 1, 20)).isEmpty();
    }

    @Test
    void pageBounds() {
        assertViolation(validate(null, 0, 20), "page", "muss zwischen 1 und 100000 liegen");
        assertViolation(validate(null, 100001, 20), "page", "muss zwischen 1 und 100000 liegen");
        assertThat(validate(null, 100000, 20)).isEmpty();
    }

    @Test
    void pageSizeBounds() {
        assertViolation(validate(null, 1, 0), "pageSize", "muss zwischen 1 und 100 liegen");
        assertViolation(validate(null, 1, 101), "pageSize", "muss zwischen 1 und 100 liegen");
        assertThat(validate(null, 1, 1)).isEmpty();
        assertThat(validate(null, 1, 100)).isEmpty();
    }
}
