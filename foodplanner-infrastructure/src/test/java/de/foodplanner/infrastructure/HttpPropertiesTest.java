package de.foodplanner.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class HttpPropertiesTest {

    @Test
    void acceptsARealContactAddress() {
        HttpProperties properties = new HttpProperties("FoodPlanner (mailto:ops@foodplanner.dev)");

        assertThat(properties.isContactAddressValid()).isTrue();
    }

    @Test
    void rejectsPlaceholderAddresses() {
        HttpProperties properties = new HttpProperties("FoodPlanner (mailto:foodplanner@example.org)");

        assertThat(properties.isContactAddressValid()).isFalse();
    }

    @Test
    void rejectsReservedSubdomainsAndTlds() {
        assertThat(new HttpProperties("mailto:ops@mail.example.org").isContactAddressValid()).isFalse();
        assertThat(new HttpProperties("mailto:ops@foodplanner.invalid").isContactAddressValid()).isFalse();
        assertThat(new HttpProperties("mailto:ops@foodplanner.test").isContactAddressValid()).isFalse();
    }

    @Test
    void acceptsAProjectUrlAsContact() {
        HttpProperties properties = new HttpProperties("FoodPlanner/0.1.0 (+https://github.com/NotoBoto/food-planner)");

        assertThat(properties.isContactAddressValid()).isTrue();
    }

    @Test
    void rejectsPlaceholderUrlsAndMissingContact() {
        assertThat(new HttpProperties("FoodPlanner (+https://example.org/foodplanner)").isContactAddressValid()).isFalse();
        assertThat(new HttpProperties("FoodPlanner (+http://localhost:8080)").isContactAddressValid()).isFalse();
        assertThat(new HttpProperties("FoodPlanner/0.1.0").isContactAddressValid()).isFalse();
    }

    @Test
    void rejectsLocalhostEvenNextToARealUrl() {
        assertThat(new HttpProperties("FoodPlanner (+https://github.com/NotoBoto/food-planner; ops@localhost)")
                .isContactAddressValid()).isFalse();
    }

    /** Der Platzhalter, der in #34 zuerst in {@code docker-compose.yml} stand. */
    @Test
    void rejectsDeineDomainPlaceholder() {
        assertThat(new HttpProperties("FoodPlanner/0.1.0 (kontakt@deine-domain.de)").isContactAddressValid()).isFalse();
    }
}
