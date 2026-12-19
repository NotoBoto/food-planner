package de.foodplanner.api.admin;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.foodplanner.application.port.CategoryCount;
import de.foodplanner.application.port.PagedResult;
import de.foodplanner.application.port.ReviewBlock;
import de.foodplanner.application.review.blocks.GetReviewBlocksHandler;
import de.foodplanner.application.review.blocks.GetReviewBlocksQuery;
import de.foodplanner.application.review.categories.GetReviewCategoriesHandler;
import de.foodplanner.application.review.categories.GetReviewCategoriesQuery;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;

/**
 * {@code GET /api/v1/admin/review} und {@code GET /api/v1/admin/review/categories} (§5.3). Der Controller bindet nur
 * die Parameter; die Grenzen prüft der {@code @Validated}-Handler (§3.2), den Schlüssel der {@link AdminKeyFilter}.
 */
@RestController
@RequestMapping("/api/v1/admin/review")
@SecurityRequirement(name = AdminConfig.OPENAPI_SCHEME)
class AdminReviewController {

    private final GetReviewBlocksHandler blocksHandler;
    private final GetReviewCategoriesHandler categoriesHandler;

    AdminReviewController(GetReviewBlocksHandler blocksHandler, GetReviewCategoriesHandler categoriesHandler) {
        this.blocksHandler = blocksHandler;
        this.categoriesHandler = categoriesHandler;
    }

    @GetMapping
    PagedResult<ReviewBlock> review(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) BigDecimal minConfidence,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        return blocksHandler.handle(new GetReviewBlocksQuery(category, minConfidence, page, pageSize));
    }

    @GetMapping("/categories")
    List<CategoryCount> reviewCategories() {
        return categoriesHandler.handle(new GetReviewCategoriesQuery());
    }
}
