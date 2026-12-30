package com.manacommunity.api.security;

import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.food.controller.DeliverySlotController;
import com.manacommunity.api.food.entity.DeliverySlotTemplate;
import com.manacommunity.api.food.repository.DeliverySlotTemplateRepository;
import com.manacommunity.api.food.service.DeliverySlotService;
import com.manacommunity.api.fresh.dispatch.controller.FreshDispatchSettlementController;
import com.manacommunity.api.fresh.dispatch.model.PurchaseOrderStatus;
import com.manacommunity.api.fresh.dispatch.service.FreshDispatchSettlementService;
import com.manacommunity.api.fresh.fulfilment.model.FreshFulfilmentGroup;
import com.manacommunity.api.fresh.fulfilment.model.FreshFulfilmentItem;
import com.manacommunity.api.fresh.fulfilment.repository.FreshFulfilmentGroupRepository;
import com.manacommunity.api.fresh.fulfilment.repository.FreshFulfilmentItemRepository;
import com.manacommunity.api.fresh.security.VendorAccess;
import com.manacommunity.api.fresh.vendor.repository.FreshVendorStaffRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.vendor.commerce.model.VendorProduct;
import com.manacommunity.api.vendor.commerce.repository.VendorProductRepository;
import com.manacommunity.api.vendor.entity.VmsVendor;
import com.manacommunity.api.vendor.repository.VmsVendorRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("A vendor's records are changed only by that vendor or its society's office")
class VendorAccessTest {

    private static final long OUR_VENDOR = 5L, OTHER_VENDOR = 6L, OURS = 1L, THEIRS = 3L, PERSON = 50L;

    private final FreshVendorStaffRepository staff = mock(FreshVendorStaffRepository.class);
    private final VmsVendorRepository vendors = mock(VmsVendorRepository.class);
    private final VendorProductRepository products = mock(VendorProductRepository.class);
    private final FreshFulfilmentItemRepository items = mock(FreshFulfilmentItemRepository.class);
    private final FreshFulfilmentGroupRepository groups = mock(FreshFulfilmentGroupRepository.class);
    private final VendorAccess access = new VendorAccess(staff, vendors, products, items, groups);

    private static UserPrincipal person(String role) {
        return new UserPrincipal(PERSON, "p@x.test", "", List.of(new SimpleGrantedAuthority("ROLE_" + role)), null, OURS);
    }

    private static VmsVendor vendor(long id, long society) {
        VmsVendor vendor = new VmsVendor();
        vendor.setId(id);
        vendor.setCommunity(Community.builder().id(society).build());
        return vendor;
    }

    private static void refused(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(AccessDeniedException.class);
    }

    @BeforeEach
    void setUp() {
        when(staff.existsByVendorIdAndUserIdAndIsActiveTrue(OUR_VENDOR, PERSON)).thenReturn(true);
        when(vendors.findById(OUR_VENDOR)).thenReturn(Optional.of(vendor(OUR_VENDOR, OURS)));
        when(vendors.findById(OTHER_VENDOR)).thenReturn(Optional.of(vendor(OTHER_VENDOR, THEIRS)));
    }

    @Test
    void byVendor() {
        assertThatCode(() -> access.requireVendor(person("VENDOR"), OUR_VENDOR)).doesNotThrowAnyException();
        refused(() -> access.requireVendor(person("VENDOR"), OTHER_VENDOR));
        refused(() -> access.requireVendor(person("VENDOR"), null));
        refused(() -> access.requireVendor(null, OUR_VENDOR));
        when(staff.existsByVendorIdAndUserIdAndIsActiveTrue(OUR_VENDOR, PERSON)).thenReturn(false);
        assertThatCode(() -> access.requireVendor(person("ADMIN"), OUR_VENDOR)).doesNotThrowAnyException();
        refused(() -> access.requireVendor(person("ADMIN"), OTHER_VENDOR));
        assertThatCode(() -> access.requireVendor(person("SUPER_ADMIN"), OTHER_VENDOR)).doesNotThrowAnyException();
    }

    @Test
    void societyStaffHandOverOnlyInTheirSociety() {
        assertThatCode(() -> access.requireVendorOrSocietyStaff(person("STAFF"), OTHER_VENDOR, OURS)).doesNotThrowAnyException();
        refused(() -> access.requireVendorOrSocietyStaff(person("STAFF"), OTHER_VENDOR, THEIRS));
        refused(() -> access.requireOffice(person("VENDOR"), OURS));
        refused(() -> access.requireOffice(person("ADMIN"), THEIRS));
    }

    @Test
    void byProduct() {
        VendorProduct theirs = new VendorProduct();
        theirs.setVendor(vendor(OTHER_VENDOR, THEIRS));
        theirs.setCommunity(Community.builder().id(THEIRS).build());
        theirs.setVendorUser(AppUser.builder().id(99L).build());
        when(products.findById(7L)).thenReturn(Optional.of(theirs));
        refused(() -> access.requireProduct(person("VENDOR"), 7L));
        theirs.setVendorUser(AppUser.builder().id(PERSON).build());
        assertThatCode(() -> access.requireProduct(person("VENDOR"), 7L)).doesNotThrowAnyException();
        assertThatThrownBy(() -> access.requireProduct(person("VENDOR"), 8L)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void orderItemMustBeOfTheOrderAndTheVendor() {
        CommerceOrder order = CommerceOrder.builder().id(20L).community(Community.builder().id(THEIRS).build()).build();
        FreshFulfilmentGroup group = new FreshFulfilmentGroup();
        group.setOrder(order);
        group.setVendor(vendor(OTHER_VENDOR, THEIRS));
        FreshFulfilmentItem item = new FreshFulfilmentItem();
        item.setFulfilmentGroup(group);
        when(items.findById(30L)).thenReturn(Optional.of(item));
        when(groups.findByOrderId(20L)).thenReturn(List.of(group));

        refused(() -> access.requireOrderItem(person("VENDOR"), 20L, 30L));
        refused(() -> access.requireOrderItem(person("VENDOR"), 20L, null));
        assertThatThrownBy(() -> access.requireOrderItem(person("SUPER_ADMIN"), 21L, 30L)).isInstanceOf(IllegalArgumentException.class);
        group.setVendor(vendor(OUR_VENDOR, OURS));
        assertThatCode(() -> access.requireOrderItem(person("VENDOR"), 20L, 30L)).doesNotThrowAnyException();
        assertThatCode(() -> access.requireOrderItem(person("VENDOR"), 20L, null)).doesNotThrowAnyException();
    }

    @Test
    void slotTemplateOfAnotherVendorStaysAsItIs() {
        DeliverySlotTemplateRepository templates = mock(DeliverySlotTemplateRepository.class);
        DeliverySlotController slots = new DeliverySlotController(mock(DeliverySlotService.class), templates, access);
        when(templates.findById(9L)).thenReturn(Optional.of(
                DeliverySlotTemplate.builder().id(9L).vendorId(OTHER_VENDOR).communityId(OURS).build()));
        DeliverySlotTemplate change = DeliverySlotTemplate.builder().vendorId(OUR_VENDOR).communityId(OURS).capacity(1).build();

        refused(() -> slots.updateTemplate(9L, change, person("VENDOR")));
        verify(templates, never()).save(any());

        change.setId(9L); // naming another record must not overwrite it
        slots.createTemplate(change, person("VENDOR"));
        verify(templates).save(org.mockito.ArgumentMatchers.argThat(t -> t.getId() == null));
    }

    @Test
    void purchaseOrderOfAnotherVendorStaysAsItIs() {
        FreshDispatchSettlementService dispatch = mock(FreshDispatchSettlementService.class);
        FreshDispatchSettlementController controller = new FreshDispatchSettlementController(dispatch, access);
        when(dispatch.vendorOfPurchaseOrder(11L)).thenReturn(OTHER_VENDOR);
        when(dispatch.vendorOfPurchaseOrder(12L)).thenReturn(OUR_VENDOR);
        PurchaseOrderStatus status = PurchaseOrderStatus.values()[0];

        refused(() -> controller.updatePurchaseOrderStatus(11L, status, person("VENDOR")));
        verify(dispatch, never()).updatePurchaseOrderStatus(any(), any());
        controller.updatePurchaseOrderStatus(12L, status, person("VENDOR"));
        verify(dispatch).updatePurchaseOrderStatus(12L, status);
    }
}
