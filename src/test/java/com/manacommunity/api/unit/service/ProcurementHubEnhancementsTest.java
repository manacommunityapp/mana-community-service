package com.manacommunity.api.unit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.controller.ProcurementHubController;
import com.manacommunity.api.controller.ProcurementHubController.CommitRequest;
import com.manacommunity.api.controller.ProcurementHubController.CreateFinanceApplicationRequest;
import com.manacommunity.api.controller.ProcurementHubController.CreateGoodsReceiptRequest;
import com.manacommunity.api.controller.ProcurementHubController.CreateSupplierInvoiceRequest;
import com.manacommunity.api.controller.ProcurementHubController.UpdateInvoiceStatusRequest;
import com.manacommunity.api.finance.entity.SocietyVendorBill;
import com.manacommunity.api.finance.repository.SocietyVendorBillRepository;
import com.manacommunity.api.model.*;
import com.manacommunity.api.procurementhub.SupplierPortalService;
import com.manacommunity.api.procurementhub.SupplierPortalService.SupplierProductInput;
import com.manacommunity.api.repository.*;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("Procurement Hub enhancements: GRN/Inventory/Finance sync, cross-community BulkBuy, MSME finance & supplier replies")
class ProcurementHubEnhancementsTest {

    private final SupplierProfileRepository supplierRepo = mock(SupplierProfileRepository.class);
    private final SupplierProductRepository productRepo = mock(SupplierProductRepository.class);
    private final ProcurementRFQRepository rfqRepo = mock(ProcurementRFQRepository.class);
    private final SupplierQuoteRepository quoteRepo = mock(SupplierQuoteRepository.class);
    private final ProcurementPORepository poRepo = mock(ProcurementPORepository.class);
    private final BulkBuyCampaignRepository campaignRepo = mock(BulkBuyCampaignRepository.class);
    private final BulkBuyCommitmentRepository commitmentRepo = mock(BulkBuyCommitmentRepository.class);
    private final AuctionBidRepository auctionBidRepo = mock(AuctionBidRepository.class);
    private final PurchaseCalendarEntryRepository calendarRepo = mock(PurchaseCalendarEntryRepository.class);
    private final SupplierPerformanceEventRepository perfRepo = mock(SupplierPerformanceEventRepository.class);
    private final LoggedInUserService loggedInUserService = mock(LoggedInUserService.class);

    private final ProcurementGoodsReceiptRepository grnRepo = mock(ProcurementGoodsReceiptRepository.class);
    private final ProcurementSupplierInvoiceRepository invoiceRepo = mock(ProcurementSupplierInvoiceRepository.class);
    private final MsmeFinanceApplicationRepository financeAppRepo = mock(MsmeFinanceApplicationRepository.class);
    private final SocietyVendorBillRepository vendorBillRepo = mock(SocietyVendorBillRepository.class);
    private final InventoryProductRepository invProductRepo = mock(InventoryProductRepository.class);
    private final InventoryLocationRepository invLocationRepo = mock(InventoryLocationRepository.class);
    private final InventoryStockQuantRepository invQuantRepo = mock(InventoryStockQuantRepository.class);
    private final CommunityRepository communityRepo = mock(CommunityRepository.class);

    private ProcurementHubController controller;
    private AppUser adminUser;
    private UserPrincipal principal;
    private Community community;
    private SupplierProfile supplier;

    @BeforeEach
    void setUp() {
        controller = new ProcurementHubController(
                supplierRepo, productRepo, rfqRepo, quoteRepo, poRepo,
                campaignRepo, commitmentRepo, auctionBidRepo, calendarRepo, perfRepo,
                new ObjectMapper(), loggedInUserService
        );
        ReflectionTestUtils.setField(controller, "grnRepo", grnRepo);
        ReflectionTestUtils.setField(controller, "invoiceRepo", invoiceRepo);
        ReflectionTestUtils.setField(controller, "financeAppRepo", financeAppRepo);
        ReflectionTestUtils.setField(controller, "societyVendorBillRepo", vendorBillRepo);
        ReflectionTestUtils.setField(controller, "inventoryProductRepo", invProductRepo);
        ReflectionTestUtils.setField(controller, "inventoryLocationRepo", invLocationRepo);
        ReflectionTestUtils.setField(controller, "inventoryStockQuantRepo", invQuantRepo);
        ReflectionTestUtils.setField(controller, "communityRepo", communityRepo);

        community = Community.builder().id(1L).name("Green Meadows").build();
        adminUser = AppUser.builder().id(10L).fullName("Asha Rao").email("asha@mana.test").phone("9900000001").community(community).build();
        principal = mock(UserPrincipal.class);
        when(loggedInUserService.resolve(principal)).thenReturn(adminUser);

        supplier = SupplierProfile.builder().id(7L).businessName("CleanCo").communityId(1L).ownerUserId(50L).build();

        when(grnRepo.save(any())).thenAnswer(i -> {
            ProcurementGoodsReceipt g = i.getArgument(0);
            g.setId(101L);
            g.setReceivedAt(LocalDateTime.now());
            g.setCreatedAt(LocalDateTime.now());
            return g;
        });
        when(invoiceRepo.save(any())).thenAnswer(i -> {
            ProcurementSupplierInvoice inv = i.getArgument(0);
            if (inv.getId() == null) inv.setId(201L);
            inv.setCreatedAt(LocalDateTime.now());
            inv.setUpdatedAt(LocalDateTime.now());
            return inv;
        });
        when(financeAppRepo.save(any())).thenAnswer(i -> {
            MsmeFinanceApplication a = i.getArgument(0);
            a.setId(301L);
            a.setCreatedAt(LocalDateTime.now());
            a.setUpdatedAt(LocalDateTime.now());
            return a;
        });
        when(poRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(campaignRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(commitmentRepo.save(any())).thenAnswer(i -> {
            BulkBuyCommitment c = i.getArgument(0);
            c.setId(401L);
            c.setCreatedAt(LocalDateTime.now());
            return c;
        });
    }

    @Test
    @DisplayName("Recording GRN fulfills PO, logs supplier performance, and increments inventory stock quant")
    void recordGrnSyncsPoAndInventory() {
        ProcurementPO po = ProcurementPO.builder()
                .id(55L).poNumber("PO-1-55").supplier(supplier).communityId(1L)
                .status(POStatus.ACKNOWLEDGED).subTotal(BigDecimal.valueOf(5000))
                .gstAmount(BigDecimal.valueOf(900)).grandTotal(BigDecimal.valueOf(5900))
                .deliveryDeadline(LocalDate.now().plusDays(5)).deliveryAddress("Main Gate")
                .build();
        po.getItems().add(POItem.builder().purchaseOrder(po).productName("Floor Cleaner").unit("litres")
                .quantity(50).pricePerUnit(BigDecimal.valueOf(100)).totalPrice(BigDecimal.valueOf(5000)).build());
        when(poRepo.findByIdAndCommunityId(55L, 1L)).thenReturn(Optional.of(po));

        InventoryLocation loc = InventoryLocation.builder().id(9L).completeName("WH/Stock").usage(InventoryLocation.LocationUsage.INTERNAL).build();
        InventoryProduct prod = InventoryProduct.builder().id(88L).name("Floor Cleaner").community(community).build();
        InventoryStockQuant quant = InventoryStockQuant.builder().id(77L).product(prod).location(loc).quantity(BigDecimal.valueOf(10)).build();

        when(invLocationRepo.findByUsageAndIsActiveTrueOrderByCompleteNameAsc(InventoryLocation.LocationUsage.INTERNAL)).thenReturn(List.of(loc));
        when(invProductRepo.findByCommunityIdAndIsActiveTrueOrderByNameAsc(1L)).thenReturn(List.of(prod));
        when(invQuantRepo.findByProductIdAndLocationId(88L, 9L)).thenReturn(Optional.of(quant));
        when(invQuantRepo.save(any())).thenAnswer(i -> i.getArgument(0));

        var resp = controller.recordGoodsReceipt(55L, new CreateGoodsReceiptRequest(
                50, 0, "CH-901", null, null, "All intact", null, null, true, "DELIVERY_ON_TIME", 5.0
        ), principal);

        assertThat(resp.getBody()).isNotNull();
        assertThat(resp.getBody().status()).isEqualTo("RECEIVED");
        assertThat(po.getStatus()).isEqualTo(POStatus.FULFILLED);
        assertThat(quant.getQuantity()).isEqualByComparingTo("60");
        verify(perfRepo).save(any(SupplierPerformanceEvent.class));
        verify(invQuantRepo).save(quant);
    }

    @Test
    @DisplayName("Recording and paying supplier invoice syncs SocietyVendorBill in Finance")
    void recordAndPayInvoiceSyncsFinanceBill() {
        ProcurementPO po = ProcurementPO.builder()
                .id(56L).poNumber("PO-1-56").supplier(supplier).communityId(1L)
                .status(POStatus.FULFILLED).subTotal(BigDecimal.valueOf(10000))
                .gstAmount(BigDecimal.valueOf(1800)).grandTotal(BigDecimal.valueOf(11800))
                .deliveryDeadline(LocalDate.now()).deliveryAddress("Main Gate")
                .build();
        when(poRepo.findByIdAndCommunityId(56L, 1L)).thenReturn(Optional.of(po));

        var created = controller.recordSupplierInvoice(56L, new CreateSupplierInvoiceRequest(
                "INV-2026-99", null, null, null, null, null, "PV-10", "Monthly stock"
        ), principal).getBody();

        assertThat(created).isNotNull();
        assertThat(created.totalAmount()).isEqualByComparingTo("11800");
        verify(vendorBillRepo).save(argThat(b -> "INV-2026-99".equals(b.getBillNumber())
                && b.getStatus() == SocietyVendorBill.BillStatus.RECEIVED));

        ProcurementSupplierInvoice persistedInv = ProcurementSupplierInvoice.builder()
                .id(201L).invoiceNumber("INV-2026-99").poId(56L).poNumber("PO-1-56")
                .supplierId(7L).communityId(1L).invoiceDate(LocalDate.now())
                .subTotal(BigDecimal.valueOf(10000)).gstAmount(BigDecimal.valueOf(1800))
                .totalAmount(BigDecimal.valueOf(11800)).status("PENDING").build();
        when(invoiceRepo.findByIdAndCommunityId(201L, 1L)).thenReturn(Optional.of(persistedInv));

        SocietyVendorBill bill = SocietyVendorBill.builder()
                .id(901L).communityId(1L).billNumber("INV-2026-99")
                .grossAmount(BigDecimal.valueOf(10000)).netPayable(BigDecimal.valueOf(11800))
                .balanceDue(BigDecimal.valueOf(11800)).status(SocietyVendorBill.BillStatus.RECEIVED).build();
        when(vendorBillRepo.findByCommunityIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(bill));

        var updated = controller.updateInvoiceStatus(201L, new UpdateInvoiceStatusRequest("PAID", "UTR-778", "Paid via NEFT"), principal).getBody();
        assertThat(updated).isNotNull();
        assertThat(updated.status()).isEqualTo("PAID");
        assertThat(bill.getStatus()).isEqualTo(SocietyVendorBill.BillStatus.PAID);
        assertThat(bill.getBalanceDue()).isEqualByComparingTo("0");
        assertThat(bill.getUtrReference()).isEqualTo("UTR-778");
    }

    @Test
    @DisplayName("Cross-community BulkBuy allows committing even after COMMITTED threshold is reached")
    void crossCommunityBulkBuyCommitWorksAfterThreshold() {
        BulkBuyCampaign campaign = BulkBuyCampaign.builder()
                .id(12L).title("Multi-Society Cleaner").productName("Cleaner").category(ProcurementCategory.CLEANING_SUPPLIES)
                .unit("litres").minOrderQuantity(100).currentQuantity(105).commitmentCount(3)
                .priceTiers("100:425.00").status(BulkBuyCampaignStatus.COMMITTED)
                .communityId(2L).crossCommunity(true).participatingCommunityIds("2")
                .deadlineDate(LocalDate.now().plusDays(10)).createdAt(LocalDateTime.now()).build();
        when(campaignRepo.findById(12L)).thenReturn(Optional.of(campaign));
        when(commitmentRepo.findByCampaignIdAndUserIdAndStatusNot(12L, 10L, CommitmentStatus.CANCELLED)).thenReturn(Optional.empty());

        var commitment = controller.commitToCampaign(12L, new CommitRequest(20), principal).getBody();
        assertThat(commitment).isNotNull();
        assertThat(commitment.communityId()).isEqualTo(1L);
        assertThat(campaign.getCurrentQuantity()).isEqualTo(125);
        assertThat(campaign.getParticipatingCommunityIds()).contains("2", "1");
    }

    @Test
    @DisplayName("MSME Finance eligibility & referral application tracking + supplier product/reply endpoints")
    void financeAndSupplierCatalogFlow() {
        when(poRepo.findByCommunityIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(
                ProcurementPO.builder().id(1L).status(POStatus.FULFILLED).grandTotal(BigDecimal.valueOf(60000)).build()
        ));
        when(supplierRepo.countVerifiedSuppliers()).thenReturn(2L);

        var elig = controller.getFinanceEligibility(principal).getBody();
        assertThat(elig).isNotNull();
        assertThat(elig.fulfilledPOs()).isEqualTo(1);
        assertThat(elig.totalSpend()).isEqualTo(60000L);

        var app = controller.submitFinanceApplication(new CreateFinanceApplicationRequest(
                "invoice-finance", "Invoice Financing", "KredX", BigDecimal.valueOf(250000), 6, "36AABCG1234F1Z5", null, "PO working capital"
        ), principal).getBody();
        assertThat(app).isNotNull();
        assertThat(app.status()).isEqualTo("REQUESTED");
        assertThat(app.partnerReference()).startsWith("REF-1-");

        SupplierPortalService portalService = new SupplierPortalService(supplierRepo, rfqRepo, quoteRepo, poRepo, auctionBidRepo);
        ReflectionTestUtils.setField(portalService, "productRepo", productRepo);
        ReflectionTestUtils.setField(portalService, "perfRepo", perfRepo);

        AppUser supUser = AppUser.builder().id(50L).phone("9876543210").build();
        when(supplierRepo.findByOwnerUserIdAndActiveTrue(50L)).thenReturn(List.of(supplier));
        when(productRepo.save(any())).thenAnswer(i -> {
            SupplierProduct sp = i.getArgument(0);
            sp.setId(701L);
            sp.setCreatedAt(LocalDateTime.now());
            return sp;
        });

        var createdProd = portalService.createProduct(supUser, new SupplierProductInput(
                null, "Mop", null, "CLEANING_SUPPLIES", "units", BigDecimal.valueOf(240), null, 10, null, 2, true
        ));
        assertThat(createdProd.name()).isEqualTo("Mop");

        SupplierPerformanceEvent ev = SupplierPerformanceEvent.builder()
                .id(801L).supplierId(7L).communityId(1L).eventType(PerformanceEventType.DELIVERY_LATE)
                .notes("Delayed 1h").createdAt(LocalDateTime.now()).build();
        when(perfRepo.findById(801L)).thenReturn(Optional.of(ev));
        when(perfRepo.save(any())).thenAnswer(i -> i.getArgument(0));

        var replied = portalService.respondToPerformanceEvent(supUser, 801L, "Traffic diversion at main road");
        assertThat(replied.supplierResponse()).isEqualTo("Traffic diversion at main road");
    }
}
