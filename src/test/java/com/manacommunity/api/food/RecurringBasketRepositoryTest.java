package com.manacommunity.api.food;

import com.manacommunity.api.food.entity.RecurringBasket;
import com.manacommunity.api.food.entity.RecurringBasket.BasketFrequency;
import com.manacommunity.api.food.entity.RecurringBasket.BasketStatus;
import com.manacommunity.api.food.repository.RecurringBasketRepository;
import com.manacommunity.api.support.BaseRepositoryTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * recurring_basket's frequency/status columns use columnDefinition naming the
 * real Postgres enum types (basket_frequency/basket_status, created by Flyway
 * in dev/prod). The test profile disables Flyway and lets Hibernate generate
 * the schema on H2, which has no such types -- init-schema.sql declares them
 * as H2 DOMAINs so Hibernate's DDL resolves. This saves/reads a row to prove
 * the enum columns actually persist correctly, not just that the table exists.
 */
class RecurringBasketRepositoryTest extends BaseRepositoryTest {

    @Autowired
    private RecurringBasketRepository repository;

    @Test
    @DisplayName("Saves and reads back a RecurringBasket with its enum columns")
    void savesAndReadsEnumColumns() {
        RecurringBasket basket = RecurringBasket.builder()
                .communityId(1L)
                .userId(10L)
                .vendorId(20L)
                .name("Weekly veggies")
                .frequency(BasketFrequency.WEEKLY)
                .status(BasketStatus.ACTIVE)
                .nextOrderDate(LocalDate.now().plusDays(7))
                .build();

        RecurringBasket saved = repository.save(basket);

        RecurringBasket found = repository.findById(saved.getId()).orElseThrow();
        assertThat(found.getFrequency()).isEqualTo(BasketFrequency.WEEKLY);
        assertThat(found.getStatus()).isEqualTo(BasketStatus.ACTIVE);

        assertThat(repository.findByUserIdAndStatusNot(10L, BasketStatus.CANCELLED))
                .extracting(RecurringBasket::getId)
                .contains(saved.getId());
    }
}
