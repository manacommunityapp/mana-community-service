package com.manacommunity.api.propertylisting;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.gate.ops.GateTestUsers;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PropertyListingServiceTest {

    private final PropertyListingRepository repo = mock(PropertyListingRepository.class);
    private final PropertyListingService service = new PropertyListingService(repo);
    private final LocalDate today = LocalDate.of(2026, 12, 7);
    private final List<PropertyListing> stored = new ArrayList<>();
    private final AppUser asha = GateTestUsers.user(1, "RESIDENT", 5);
    private final AppUser ravi = GateTestUsers.user(2, "RESIDENT", 5);

    PropertyListingServiceTest() {
        when(repo.save(any())).thenAnswer(call -> {
            PropertyListing l = call.getArgument(0);
            if (l.getId() == null) {
                l.setId((long) stored.size() + 1);
                stored.add(l);
            }
            return l;
        });
        when(repo.findById(any())).thenAnswer(call -> stored.stream().filter(l -> l.getId().equals(call.getArgument(0))).findFirst());
        when(repo.findByCommunityIdAndStatusOrderByCreatedAtDesc(any(), any())).thenAnswer(call ->
                stored.stream().filter(l -> l.getStatus() == call.getArgument(1)).toList());
        when(repo.findByCommunityIdAndOwnerIdOrderByCreatedAtDesc(any(), any())).thenAnswer(call ->
                stored.stream().filter(l -> l.getOwnerId().equals(call.getArgument(1))).toList());
        when(asha.getTower()).thenReturn("B");
        when(asha.getFlatNo()).thenReturn("204");
    }

    private PropertyListingService.Input rent(String title, String price, Integer bedrooms, String furnishing) {
        return new PropertyListingService.Input("rent", title, "Sunny and quiet", new BigDecimal(price), new BigDecimal("60000"),
                bedrooms, 2, 1100, furnishing, "2026-12-20", List.of("https://files.example/1.jpg"));
    }

    @Test
    @DisplayName("a resident lists a flat; it shows the flat and the owner, and past availability becomes today")
    void creating() {
        PropertyListing made = service.create(asha, rent("2BHK in B", "30000", 2, "semi"), today);
        assertThat(made.getFlatLabel()).isEqualTo("B 204");
        assertThat(made.getKind()).isEqualTo(PropertyListing.Kind.RENT);
        assertThat(made.getFurnishing()).isEqualTo("SEMI");
        assertThat(made.getStatus()).isEqualTo(PropertyListing.Status.ACTIVE);

        PropertyListing soon = service.create(asha, new PropertyListingService.Input("PG", "Room", null, new BigDecimal("9000"), null, 1, 1, 200,
                null, "2026-01-01", List.of()), today);
        assertThat(soon.getAvailableFrom()).isEqualTo(today);
    }

    @Test
    @DisplayName("refused: no title, a zero price, an odd furnishing, photos that are not uploads, a made-up type")
    void refusals() {
        assertThatThrownBy(() -> service.create(asha, rent(" ", "100", 1, null), today)).hasMessageContaining("title");
        assertThatThrownBy(() -> service.create(asha, rent("T", "0", 1, null), today)).hasMessageContaining("price");
        assertThatThrownBy(() -> service.create(asha, rent("T", "100", 1, "lavish"), today)).hasMessageContaining("Furnishing");
        assertThatThrownBy(() -> service.create(asha, new PropertyListingService.Input("RENT", "T", null, new BigDecimal("100"), null, 1, 1, 1, null, null,
                List.of("javascript:alert(1)")), today)).hasMessageContaining("photos");
        assertThatThrownBy(() -> service.create(asha, new PropertyListingService.Input("BARTER", "T", null, new BigDecimal("100"), null, 1, 1, 1, null, null,
                List.of()), today)).isInstanceOf(InvalidInputException.class);
    }

    @Test
    @DisplayName("search narrows by type, price, bedrooms, furnishing, availability and words, within the society")
    void searching() {
        service.create(asha, rent("Cosy 1BHK", "18000", 1, "full"), today);
        service.create(asha, rent("Big 3BHK balcony", "45000", 3, "unfurnished"), today);
        service.create(ravi, new PropertyListingService.Input("SALE", "2BHK for sale", "Corner flat", new BigDecimal("9500000"), null, 2, 2, 1200, "SEMI", null, List.of()), today);

        assertThat(service.search(ravi, new PropertyListingService.Filter(null, null, null, null, null, null, null))).hasSize(3);
        assertThat(service.search(ravi, new PropertyListingService.Filter("rent", null, null, null, null, null, null))).hasSize(2);
        assertThat(service.search(ravi, new PropertyListingService.Filter("RENT", null, new BigDecimal("20000"), null, null, null, null)))
                .extracting(PropertyListing::getTitle).containsExactly("Cosy 1BHK");
        assertThat(service.search(ravi, new PropertyListingService.Filter(null, null, null, 2, null, null, null))).hasSize(2);
        assertThat(service.search(ravi, new PropertyListingService.Filter(null, null, null, null, "full", null, null))).hasSize(1);
        assertThat(service.search(ravi, new PropertyListingService.Filter(null, null, null, null, null, LocalDate.of(2026, 12, 10), null)))
                .extracting(PropertyListing::getTitle).containsExactly("2BHK for sale");
        assertThat(service.search(ravi, new PropertyListingService.Filter(null, null, null, null, null, null, "BALCONY"))).hasSize(1);
        assertThat(service.mine(asha)).hasSize(2);
    }

    @Test
    @DisplayName("the owner edits and closes; a neighbour cannot; the office can take a listing down")
    void managing() {
        PropertyListing made = service.create(asha, rent("2BHK in B", "30000", 2, null), today);
        assertThatThrownBy(() -> service.update(ravi, made.getId(), rent("Mine now", "1", 1, null), today)).isInstanceOf(UnauthorizedActionException.class);
        assertThatThrownBy(() -> service.close(ravi, made.getId())).isInstanceOf(UnauthorizedActionException.class);
        assertThat(service.update(asha, made.getId(), rent("2BHK renovated", "32000", 2, null), today).getTitle()).isEqualTo("2BHK renovated");

        AppUser office = GateTestUsers.user(3, "ADMIN", 5);
        assertThat(service.close(office, made.getId()).getStatus()).isEqualTo(PropertyListing.Status.CLOSED);
        assertThat(service.search(ravi, new PropertyListingService.Filter(null, null, null, null, null, null, null))).isEmpty();
        assertThatThrownBy(() -> service.update(asha, made.getId(), rent("Back", "1", 1, null), today)).hasMessageContaining("closed");
    }

    @Test
    @DisplayName("one resident can keep ten listings open at a time")
    void limit() {
        for (int i = 0; i < 10; i++) {
            service.create(asha, rent("Place " + i, "10000", 1, null), today);
        }
        assertThatThrownBy(() -> service.create(asha, rent("One more", "10000", 1, null), today)).hasMessageContaining("10 listings");
    }
}
