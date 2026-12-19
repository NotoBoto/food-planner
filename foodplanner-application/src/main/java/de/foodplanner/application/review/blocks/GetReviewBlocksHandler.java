package de.foodplanner.application.review.blocks;

import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

import de.foodplanner.application.port.PageRequest;
import de.foodplanner.application.port.PagedResult;
import de.foodplanner.application.port.ReviewBlock;
import de.foodplanner.application.port.ReviewFilter;
import de.foodplanner.application.port.ReviewRepository;
import jakarta.validation.Valid;

/**
 * Gescrapte Zeilen mit offenen Kandidaten, bester Score zuerst (§5.3). {@code minConfidence} wirkt auf den besten
 * offenen Kandidaten eines Blocks, wie „Alle ab 90 % auswählen" in der Oberfläche.
 */
@Service
@Validated
public class GetReviewBlocksHandler {

    private final ReviewRepository reviewRepository;

    public GetReviewBlocksHandler(ReviewRepository reviewRepository) {
        this.reviewRepository = reviewRepository;
    }

    public PagedResult<ReviewBlock> handle(@Valid GetReviewBlocksQuery query) {
        // Normalisierung, keine Validierung: ein leerer Kategorie-Parameter (?category=) heißt "kein Filter".
        String category = query.category() == null || query.category().isBlank() ? null : query.category();
        return reviewRepository.blocks(new ReviewFilter(category, query.minConfidence()),
                new PageRequest(query.page(), query.pageSize()));
    }
}
