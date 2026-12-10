package de.foodplanner.ingestion;

import java.util.Set;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import de.foodplanner.application.ScrapedPageRepository;
import de.foodplanner.application.port.ProductRepository;
import de.foodplanner.application.port.ReviewRepository;
import de.foodplanner.application.scrape.write.WriteScrapedRowHandler;
import de.foodplanner.domain.ScrapedRowValidator;

/** Beans, die nur die Ingestion braucht (Composition Root #2, §3.3). */
@Configuration
@EnableConfigurationProperties(NonFoodProperties.class)
public class IngestionConfiguration {

    @Bean
    ScrapedRowValidator scrapedRowValidator(NonFoodProperties properties) {
        return new ScrapedRowValidator(Set.copyOf(properties.nonFoodCategories()));
    }

    @Bean
    WriteScrapedRowHandler writeScrapedRowHandler(ScrapedPageRepository pages, ProductRepository products,
            ReviewRepository review) {
        return new WriteScrapedRowHandler(pages, products, review);
    }
}
