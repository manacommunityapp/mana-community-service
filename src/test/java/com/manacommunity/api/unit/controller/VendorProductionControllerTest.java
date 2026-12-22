package com.manacommunity.api.unit.controller;

import com.manacommunity.api.fresh.security.FreshFulfilmentAccess;
import com.manacommunity.api.freshkitchen.controller.VendorProductionController;
import com.manacommunity.api.freshkitchen.dto.BatchReleaseRequest;
import com.manacommunity.api.freshkitchen.dto.ProductionBatchDto;
import com.manacommunity.api.freshkitchen.dto.VendorCapacityDto;
import com.manacommunity.api.freshkitchen.model.BatchStatus;
import com.manacommunity.api.freshkitchen.service.FreshKitchenService;
import com.manacommunity.api.freshkitchen.service.VendorProductionCapacityService;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("Kitchen production uses the signed-in Fresh vendor identity")
class VendorProductionControllerTest {

    private final VendorProductionCapacityService capacityService = mock(VendorProductionCapacityService.class);
    private final FreshKitchenService freshKitchenService = mock(FreshKitchenService.class);
    private final FreshFulfilmentAccess freshAccess = mock(FreshFulfilmentAccess.class);
    private final VendorProductionController controller =
            new VendorProductionController(capacityService, freshKitchenService, freshAccess);

    private static UserPrincipal vendorPrincipal(long userId) {
        return new UserPrincipal(
                userId, "vendor@mana.test", "pass",
                List.of(new SimpleGrantedAuthority("ROLE_VENDOR")), null);
    }

    @Test
    @DisplayName("Rejects the legacy v-kitchen-01 placeholder and resolves the Fresh vendor ID on batch creation")
    void resolvesFreshVendorOnBatchCreate() {
        UserPrincipal caller = vendorPrincipal(10L);
        when(freshAccess.vendorIds(caller)).thenReturn(Set.of(42L));

        ProductionBatchDto fakeReq = ProductionBatchDto.builder()
                .vendorId("v-kitchen-01")
                .productId("idli-batter")
                .productName("Idli Batter")
                .build();
        assertThatThrownBy(() -> controller.createBatch(fakeReq, caller))
                .isInstanceOf(AccessDeniedException.class);

        ProductionBatchDto realReq = ProductionBatchDto.builder()
                .productId("idli-batter")
                .productName("Idli Batter")
                .batchQuantity(25)
                .build();
        when(freshKitchenService.createProductionBatch(any())).thenAnswer(inv -> inv.getArgument(0));

        ProductionBatchDto created = controller.createBatch(realReq, caller).getBody();
        assertThat(created).isNotNull();
        assertThat(created.getVmsVendorId()).isEqualTo(42L);
        assertThat(created.getVendorId()).isEqualTo("42");
    }

    @Test
    @DisplayName("Lists batches and capacity for the signed-in Fresh vendor without requiring a vendorId param")
    void listsBatchesAndCapacityForOwnedVendor() {
        UserPrincipal caller = vendorPrincipal(11L);
        LocalDate date = LocalDate.of(2026, 12, 22);
        when(freshAccess.vendorIds(caller)).thenReturn(Set.of(77L));
        when(freshKitchenService.getBatchesByVmsVendors(Set.of(77L), date))
                .thenReturn(List.of(ProductionBatchDto.builder().batchNumber("B-1").vmsVendorId(77L).build()));
        when(capacityService.getCapacityForVmsVendors(Set.of(77L), date))
                .thenReturn(List.of(VendorCapacityDto.builder().vmsVendorId(77L).vendorId("77").build()));

        assertThat(controller.getBatches(null, date, caller).getBody())
                .extracting(ProductionBatchDto::getBatchNumber)
                .containsExactly("B-1");
        assertThat(controller.getCapacity(null, date, caller).getBody())
                .extracting(VendorCapacityDto::getVmsVendorId)
                .containsExactly(77L);
    }

    @Test
    @DisplayName("Prevents releasing another Fresh vendor's batch")
    void blocksReleasingForeignBatch() {
        UserPrincipal caller = vendorPrincipal(12L);
        when(freshAccess.vendorIds(caller)).thenReturn(Set.of(42L));
        when(freshKitchenService.getBatchByNumber("B-FOREIGN"))
                .thenReturn(ProductionBatchDto.builder().batchNumber("B-FOREIGN").vendorId("99").vmsVendorId(99L).build());

        BatchReleaseRequest releaseReq = BatchReleaseRequest.builder().storageTempCelsius(new BigDecimal("3.0")).build();
        assertThatThrownBy(() -> controller.releaseBatch("B-FOREIGN", releaseReq, caller))
                .isInstanceOf(AccessDeniedException.class);
        verify(freshKitchenService, never()).releaseBatch(any(), any());

        when(freshKitchenService.getBatchByNumber("B-OWN"))
                .thenReturn(ProductionBatchDto.builder().batchNumber("B-OWN").vendorId("42").vmsVendorId(42L).build());
        when(freshKitchenService.releaseBatch("B-OWN", releaseReq))
                .thenReturn(ProductionBatchDto.builder().batchNumber("B-OWN").batchStatus(BatchStatus.RELEASED).build());

        assertThat(controller.releaseBatch("B-OWN", releaseReq, caller).getBody().getBatchStatus())
                .isEqualTo(BatchStatus.RELEASED);
    }
}
