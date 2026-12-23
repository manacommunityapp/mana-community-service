package com.manacommunity.api.unit.service;

import com.manacommunity.api.freshkitchen.model.VendorProductionCapacity;
import com.manacommunity.api.freshkitchen.repository.FoodProductionBatchRepository;
import com.manacommunity.api.freshkitchen.repository.VendorProductionCapacityRepository;
import com.manacommunity.api.freshkitchen.service.VendorProductionCapacityService;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Capacity held for a basket that will not be made goes back to the kitchen. */
class CapacityReleaseTest {

    private final VendorProductionCapacityRepository repo = mock(VendorProductionCapacityRepository.class);
    private final VendorProductionCapacityService service =
            new VendorProductionCapacityService(repo, mock(FoodProductionBatchRepository.class));
    private final LocalDate day = LocalDate.of(2026, 12, 24);

    private VendorProductionCapacity cap(int max, int reserved) {
        return VendorProductionCapacity.builder().vendorId("VND-1").productId("BATTER-1KG").productionDate(day)
                .maxCapacity(max).reservedQuantity(reserved).availableQuantity(Math.max(0, max - reserved))
                .isSoldOut(reserved >= max).build();
    }

    @Test
    void releasingReopensASoldOutKitchen() {
        VendorProductionCapacity full = cap(10, 10);
        when(repo.findByProductIdAndProductionDate("BATTER-1KG", day)).thenReturn(List.of(full));

        assertThat(service.releaseAnyCapacity("BATTER-1KG", day, 2)).isEqualTo(2);
        assertThat(full.getReservedQuantity()).isEqualTo(8);
        assertThat(full.getAvailableQuantity()).isEqualTo(2);
        assertThat(full.getIsSoldOut()).isFalse();
    }

    @Test
    void neverReleasesMoreThanIsReserved() {
        VendorProductionCapacity a = cap(10, 1);
        VendorProductionCapacity b = cap(10, 2);
        when(repo.findByProductIdAndProductionDate("BATTER-1KG", day)).thenReturn(List.of(a, b));

        assertThat(service.releaseAnyCapacity("BATTER-1KG", day, 5)).isEqualTo(3);
        assertThat(a.getReservedQuantity()).isZero();
        assertThat(b.getReservedQuantity()).isZero();
    }
}
