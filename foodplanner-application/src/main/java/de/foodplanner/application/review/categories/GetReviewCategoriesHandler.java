package de.foodplanner.application.review.categories;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

import de.foodplanner.application.port.CategoryCount;
import de.foodplanner.application.port.ReviewRepository;

/**
 * Anzahl der Review-Blöcke je Kategorie (§5.3), über dieselben Zeilen wie die Review-Liste, aber ohne deren Filter.
 * Zeilen ohne Kategorie zählen nicht mit; ohne Kategoriefilter bleiben sie in der Liste sichtbar.
 */
@Service
@Validated
public class GetReviewCategoriesHandler {

    private final ReviewRepository reviewRepository;

    public GetReviewCategoriesHandler(ReviewRepository reviewRepository) {
        this.reviewRepository = reviewRepository;
    }

    public List<CategoryCount> handle(GetReviewCategoriesQuery query) {
        return reviewRepository.categories();
    }
}
