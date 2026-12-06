package com.manacommunity.api.events.service;

import com.manacommunity.api.events.entity.EventCommunity;
import com.manacommunity.api.events.entity.EventTicketCategory;
import com.manacommunity.api.events.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;

/**
 * The listed fee per person for an activity, read from the event, seva, meal, competition or ticket
 * category named by its activity id. An empty answer means no price is on record, which is not the
 * same as free.
 */
@Component
@RequiredArgsConstructor
public class EventFeeResolver {

    private final PoojaSevaRepository sevas;
    private final LunchDinnerRepository meals;
    private final CompetitionRepository competitions;
    private final CulturalEventRepository culturalEvents;
    private final EventCommunityRepository events;
    private final EventTicketCategoryRepository ticketCategories;

    public record Quote(BigDecimal feePerPerson, String title) {
    }

    /** @param passChoices ticket type and pass type as chosen; they may name a ticket category of an event */
    public Optional<Quote> quote(String activityId, String... passChoices) {
        if (activityId == null || activityId.isBlank()) {
            return Optional.empty();
        }
        String id = activityId.trim();
        try {
            if (id.startsWith("pooja-")) {
                return sevas.findById(number(id, "pooja-"))
                        .flatMap(s -> listed(s.getIsFree(), s.getFee(), s.getName()));
            }
            if (id.startsWith("food-")) {
                return meals.findById(number(id, "food-"))
                        .flatMap(m -> listed(m.getIsFree(), m.getFee(), m.getName()));
            }
            if (id.startsWith("comp-")) {
                return competitions.findById(number(id, "comp-"))
                        .flatMap(c -> listed(c.getIsFree(), c.getFee(), c.getName()));
            }
            if (id.startsWith("cultural-") || id.startsWith("cult-")) {
                // Cultural performances carry no fee at all.
                return culturalEvents.findById(number(id.replaceFirst("^(cultural|cult)-", ""), ""))
                        .map(c -> new Quote(BigDecimal.ZERO, c.getName()));
            }
            return events.findById(number(id, "event-")).flatMap(e -> eventQuote(e, passChoices));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    private Optional<Quote> eventQuote(EventCommunity event, String[] choices) {
        Optional<BigDecimal> chosen = ticketCategories.findByEventIdOrderByDisplayOrderAscIdAsc(event.getId()).stream()
                .filter(t -> !Boolean.FALSE.equals(t.getIsActive()))
                .filter(t -> named(t, choices))
                .map(EventTicketCategory::getPrice)
                .filter(Objects::nonNull)
                .map(BigDecimal::valueOf)
                .max(BigDecimal::compareTo);
        if (chosen.isPresent()) {
            return Optional.of(new Quote(chosen.get(), event.getTitle()));
        }
        if (event.getPriceType() == EventCommunity.PriceType.FREE) {
            return Optional.of(new Quote(BigDecimal.ZERO, event.getTitle()));
        }
        return event.getPrice() == null || event.getPrice() <= 0 ? Optional.empty()
                : Optional.of(new Quote(BigDecimal.valueOf(event.getPrice()), event.getTitle()));
    }

    private static boolean named(EventTicketCategory category, String[] choices) {
        return choices != null && Arrays.stream(choices).filter(Objects::nonNull).map(String::trim)
                .anyMatch(c -> c.equalsIgnoreCase(category.getName()) || c.equalsIgnoreCase(category.getTicketCode()));
    }

    private static Optional<Quote> listed(Boolean free, BigDecimal fee, String title) {
        if (Boolean.TRUE.equals(free)) {
            return Optional.of(new Quote(BigDecimal.ZERO, title));
        }
        return fee == null || fee.signum() < 0 ? Optional.empty() : Optional.of(new Quote(fee, title));
    }

    private static Long number(String id, String prefix) {
        return Long.valueOf(id.startsWith(prefix) ? id.substring(prefix.length()) : id);
    }

    /** What a member's own booking should say about money. */
    public record Charge(double fee, String paymentStatus) {
    }

    public static Charge chargeFor(Optional<Quote> quote, int people, boolean proofSupplied) {
        if (quote.isEmpty()) {
            return new Charge(0.0, "PENDING"); // the office confirms what is due
        }
        double fee = quote.get().feePerPerson().multiply(BigDecimal.valueOf(Math.max(1, people))).doubleValue();
        return new Charge(fee, fee <= 0 ? "FREE" : proofSupplied ? "PENDING" : "INITIATED");
    }

    public static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
