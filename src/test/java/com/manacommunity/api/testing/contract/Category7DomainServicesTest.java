package com.manacommunity.api.testing.contract;

import com.manacommunity.api.adtech.dto.AdTechDtos.*;
import com.manacommunity.api.adtech.entity.*;
import com.manacommunity.api.adtech.repository.*;
import com.manacommunity.api.adtech.service.AdPacingRedisService;
import com.manacommunity.api.adtech.service.AdTechCampaignManagementService;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.pet.dto.PetServiceDtos.*;
import com.manacommunity.api.pet.entity.PetServiceBooking;
import com.manacommunity.api.pet.entity.PetServiceProvider;
import com.manacommunity.api.pet.repository.PetRepository;
import com.manacommunity.api.pet.repository.PetServiceBookingRepository;
import com.manacommunity.api.pet.repository.PetServiceProviderRepository;
import com.manacommunity.api.pet.service.PetServiceMarketplaceService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.vendor.dto.VmsProcurementDtos.ThreeWayMatchResultDto;
import com.manacommunity.api.vendor.entity.*;
import com.manacommunity.api.vendor.repository.*;
import com.manacommunity.api.vendor.service.VmsProcurementService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class Category7DomainServicesTest {

    @Mock private PetServiceProviderRepository providerRepo;
    @Mock private PetServiceBookingRepository bookingRepo;
    @Mock private PetRepository petRepo;
    @InjectMocks private PetServiceMarketplaceService petMarketplaceService;

    @Mock private AdCampaignRepository campaignRepository;
    @Mock private AdCreativeRepository creativeRepository;
    @Mock private AdImpressionRepository impressionRepository;
    @Mock private AdClickRepository clickRepository;
    @Mock private AdAdvertiserRepository advertiserRepository;
    @Mock private AdPlacementRepository placementRepository;
    @Mock private AdCommunityInventoryRepository inventoryRepository;
    @Mock private AdCampaignLeadRepository leadRepository;
    @Mock private AdCampaignActivationRepository activationRepository;
    @Mock private AdCampaignAuditRepository auditRepository;
    @Mock private VoucherClaimRepository voucherClaimRepository;
    @Mock private VoucherRedemptionRepository voucherRedemptionRepository;
    @Mock private AdPacingRedisService pacingRedisService;
    @InjectMocks private AdTechCampaignManagementService adTechManagementService;

    @Mock private VmsPurchaseRequestRepository prRepo;
    @Mock private VmsQuotationRepository quotationRepo;
    @Mock private VmsPurchaseOrderRepository poRepo;
    @Mock private VmsPurchaseOrderItemRepository poItemRepo;
    @Mock private VmsGoodsReceiptRepository grnRepo;
    @Mock private VmsGoodsReceiptItemRepository grnItemRepo;
    @Mock private VmsInvoiceRepository invoiceRepo;
    @Mock private VmsInvoiceItemRepository invoiceItemRepo;
    @Mock private VmsVendorRepository vendorRepo;
    @InjectMocks private VmsProcurementService vmsProcurementService;

    @Test
    void petServiceBookingRejectsCrossCommunityProviderAndPersistsOwnCommunity() {
        Community c10 = new Community();
        c10.setId(10L);
        Community c20 = new Community();
        c20.setId(20L);

        AppUser caller = new AppUser();
        caller.setId(42L);
        caller.setFullName("Riya");
        caller.setCommunity(c10);

        PetServiceProvider foreignProvider = PetServiceProvider.builder()
                .id(8L).name("Other Vet").serviceType("VET").community(c20).isAvailable(true).build();
        when(providerRepo.findById(8L)).thenReturn(Optional.of(foreignProvider));

        PetBookingRequest req = new PetBookingRequest(null, "Milo", "Riya", "9999999999",
                "A", "102", LocalDate.now().plusDays(1), "11:00 AM", "Annual check");
        assertThrows(UnauthorizedActionException.class,
                () -> petMarketplaceService.bookService(caller, 8L, req));

        PetServiceProvider localProvider = PetServiceProvider.builder()
                .id(7L).name("Community Vet").serviceType("VET").community(c10)
                .basePrice(new BigDecimal("650")).isAvailable(true).build();
        when(providerRepo.findById(7L)).thenReturn(Optional.of(localProvider));
        when(bookingRepo.save(any())).thenAnswer(inv -> {
            PetServiceBooking b = inv.getArgument(0);
            b.setId(101L);
            return b;
        });

        PetBookingDto saved = petMarketplaceService.bookService(caller, 7L, req);
        assertEquals("CONFIRMED", saved.status());
        assertEquals(new BigDecimal("650"), saved.amount());
        assertEquals("Milo", saved.petName());
    }

    @Test
    void adTechAuthoringApprovalAndReportAggregationWork() {
        UUID campId = UUID.randomUUID();
        AdCampaignEntity entity = new AdCampaignEntity();
        entity.setCampaignId(campId);
        entity.setStatus("DRAFT");
        entity.setSpentPaise(2500L);
        entity.setObjective("LEAD_GENERATION");

        when(campaignRepository.findByCampaignIdAndDeletedFalse(campId)).thenReturn(Optional.of(entity));
        when(campaignRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        adTechManagementService.submitCampaign(campId.toString(), 1L);
        assertEquals("IN_REVIEW", entity.getStatus());

        adTechManagementService.approveCampaign(campId.toString(), 1L);
        assertEquals("ACTIVE", entity.getStatus());
        verify(pacingRedisService).unhaltCampaign(campId.toString());
        verify(auditRepository, times(2)).save(any());

        AdImpressionEntity imp = new AdImpressionEntity();
        imp.setImpressionId(UUID.randomUUID());
        imp.setCampaignId(campId);
        imp.setUserId("u1");
        imp.setSocietyId("10");
        imp.setPlacementId("community_feed");
        imp.setCostPaise(100L);
        imp.setViewable(true);
        imp.setFiredAt(Instant.now());

        AdClickEntity click = new AdClickEntity();
        click.setImpressionId(imp.getImpressionId());
        click.setCampaignId(campId);

        when(impressionRepository.findByCampaignId(campId)).thenReturn(List.of(imp));
        when(clickRepository.findByCampaignId(campId)).thenReturn(List.of(click));
        when(leadRepository.findByCampaignIdOrderByCreatedAtDesc(campId)).thenReturn(List.of());
        when(activationRepository.findByCampaignIdOrderByStartsAtAsc(campId)).thenReturn(List.of());
        when(voucherClaimRepository.findByCid(campId.toString())).thenReturn(List.of());

        CampaignReportDto report = adTechManagementService.getCampaignReport(campId.toString());
        assertEquals(1L, report.impressions());
        assertEquals(1L, report.clicks());
        assertEquals(100.0, report.clickThroughRate());
        assertEquals(1, report.breakdowns().size());
    }

    @Test
    void threeWayMatchDetectsMatchAndQuantityDiscrepancy() {
        Community c10 = new Community();
        c10.setId(10L);
        VmsVendor vendor = VmsVendor.builder().id(5L).businessName("Acme Supplies").build();
        VmsPurchaseOrder po = VmsPurchaseOrder.builder()
                .id(20L).poNumber("PO-20").vendor(vendor).community(c10)
                .totalAmount(new BigDecimal("1000")).grandTotal(new BigDecimal("1000")).build();
        VmsPurchaseOrderItem poItem = VmsPurchaseOrderItem.builder()
                .id(200L).purchaseOrder(po).itemName("LED Floodlight").quantity(new BigDecimal("10"))
                .unitPrice(new BigDecimal("100")).total(new BigDecimal("1000")).build();
        VmsGoodsReceipt grn = VmsGoodsReceipt.builder()
                .id(30L).grnNumber("GRN-30").purchaseOrder(po).vendor(vendor).community(c10).build();
        VmsGoodsReceiptItem grnItem = VmsGoodsReceiptItem.builder()
                .id(300L).goodsReceipt(grn).poItem(poItem).itemName("LED Floodlight")
                .orderedQuantity(new BigDecimal("10")).receivedQuantity(new BigDecimal("10"))
                .acceptedQuantity(new BigDecimal("10")).build();
        VmsInvoice invoice = VmsInvoice.builder()
                .id(50L).invoiceNumber("INV-50").vendor(vendor).purchaseOrder(po).community(c10)
                .totalAmount(new BigDecimal("1000")).status(VmsInvoice.InvoiceStatus.SENT).build();
        VmsInvoiceItem invItem = VmsInvoiceItem.builder()
                .id(500L).invoice(invoice).description("LED Floodlight").quantity(new BigDecimal("10"))
                .unitPrice(new BigDecimal("100")).total(new BigDecimal("1000")).build();

        when(invoiceRepo.findByIdAndCommunityId(50L, 10L)).thenReturn(Optional.of(invoice));
        when(poItemRepo.findByPurchaseOrderIdOrderBySortOrder(20L)).thenReturn(List.of(poItem));
        when(grnRepo.findByCommunityIdAndPurchaseOrderIdOrderByCreatedAtDesc(10L, 20L)).thenReturn(List.of(grn));
        when(grnItemRepo.findByGoodsReceiptIdOrderBySortOrder(30L)).thenReturn(List.of(grnItem));
        when(invoiceItemRepo.findByInvoiceIdOrderBySortOrder(50L)).thenReturn(List.of(invItem));

        ThreeWayMatchResultDto okResult = vmsProcurementService.performThreeWayMatch(10L, 50L);
        assertTrue(okResult.matched());
        assertFalse(okResult.quantityDiscrepancy());

        // Short receipt triggers quantity discrepancy and marks invoice DISPUTED
        grnItem.setAcceptedQuantity(new BigDecimal("6"));
        ThreeWayMatchResultDto shortResult = vmsProcurementService.performThreeWayMatch(10L, 50L);
        assertFalse(shortResult.matched());
        assertTrue(shortResult.quantityDiscrepancy());
        assertEquals(VmsInvoice.InvoiceStatus.DISPUTED, invoice.getStatus());
        verify(invoiceRepo).save(invoice);
    }
}
