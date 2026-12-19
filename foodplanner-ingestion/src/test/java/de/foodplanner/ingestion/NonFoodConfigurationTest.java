package de.foodplanner.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import de.foodplanner.application.ScrapedPageRepository;
import de.foodplanner.application.port.ProductRepository;
import de.foodplanner.application.port.ReviewRepository;
import de.foodplanner.domain.RawProduct;
import de.foodplanner.domain.ScrapedRow;
import de.foodplanner.domain.ScrapedRowValidator;
import de.foodplanner.domain.product.Unit;

/** {@code ingestion.non-food-categories} kommt beim {@link ScrapedRowValidator} an (§6.1). */
class NonFoodConfigurationTest {

    private static final RawProduct DETERGENT = new RawProduct("Waschmittel 20 WL", 399L,
            "https://www.aldi-sued.de/produkt/waschmittel", List.of("Startseite", "Haushaltsartikel", "Waschmittel"),
            null, "4711", null, null, 1500, Unit.G);

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(IngestionConfiguration.class)
            .withBean(ScrapedPageRepository.class, () -> mock(ScrapedPageRepository.class))
            .withBean(ProductRepository.class, () -> mock(ProductRepository.class))
            .withBean(ReviewRepository.class, () -> mock(ReviewRepository.class));

    @Test
    void aConfiguredCategoryMarksTheRowNotFood() {
        runner.withPropertyValues("ingestion.non-food-categories=Drogerie, haushaltsartikel")
                .run(context -> assertThat(validate(context.getBean(ScrapedRowValidator.class)).notFood()).isTrue());
    }

    @Test
    void withoutTheSettingNothingIsMarked() {
        runner.run(context -> assertThat(validate(context.getBean(ScrapedRowValidator.class)).notFood()).isFalse());
    }

    @Test
    void anEmptySettingMarksNothing() {
        runner.withPropertyValues("ingestion.non-food-categories=")
                .run(context -> assertThat(validate(context.getBean(ScrapedRowValidator.class)).notFood()).isFalse());
    }

    @Test
    void theShippedDefaultMarksHouseholdAndPetSupplies() {
        runner.withInitializer(new ConfigDataApplicationContextInitializer())
                .run(context -> {
                    ScrapedRowValidator validator = context.getBean(ScrapedRowValidator.class);
                    assertThat(validate(validator).notFood()).isTrue();
                    assertThat(validator.validate(inCategory("Tierbedarf")).orElseThrow().notFood()).isTrue();
                    assertThat(validator.validate(inCategory("Milch")).orElseThrow().notFood()).isFalse();
                });
    }

    @Test
    void anEmptySettingOverridesTheShippedDefault() {
        runner.withInitializer(new ConfigDataApplicationContextInitializer())
                .withPropertyValues("ingestion.non-food-categories=")
                .run(context -> assertThat(validate(context.getBean(ScrapedRowValidator.class)).notFood()).isFalse());
    }

    private static RawProduct inCategory(String category) {
        return new RawProduct("Artikel", 199L, "https://www.aldi-sued.de/produkt/x", List.of("Startseite", category),
                null, null, null, null, null, Unit.G);
    }

    private static ScrapedRow validate(ScrapedRowValidator validator) {
        return validator.validate(DETERGENT).orElseThrow();
    }
}
