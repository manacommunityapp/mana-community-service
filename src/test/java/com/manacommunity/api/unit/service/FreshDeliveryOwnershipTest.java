package com.manacommunity.api.unit.service;

import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.api.commerce.core.model.CommerceOrderItem;
import com.manacommunity.api.commerce.core.model.CommerceOrderStatus;
import com.manacommunity.api.commerce.core.repository.CommerceOrderItemRepository;
import com.manacommunity.api.commerce.core.repository.CommerceOrderRepository;
import com.manacommunity.api.exception.HandoverLockoutException;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.food.service.OrderRefundService;
import com.manacommunity.api.fresh.catalog.repository.FreshProductCatalogProfileRepository;
import com.manacommunity.api.fresh.dispatch.repository.FreshDeliveryAttemptLogRepository;
import com.manacommunity.api.fresh.dispatch.service.FreshDeliveryLifecycleService;
import com.manacommunity.api.fresh.fulfilment.dto.UpdateFulfilmentGroupStatusRequest;
import com.manacommunity.api.fresh.fulfilment.dto.VerifyHandoverRequest;
import com.manacommunity.api.fresh.fulfilment.model.FreshFulfilmentGroup;
import com.manacommunity.api.fresh.fulfilment.model.FreshFulfilmentItem;
import com.manacommunity.api.fresh.fulfilment.model.FulfilmentGroupStatus;
import com.manacommunity.api.fresh.fulfilment.repository.FreshFulfilmentGroupRepository;
import com.manacommunity.api.fresh.fulfilment.repository.FreshFulfilmentItemRepository;
import com.manacommunity.api.fresh.fulfilment.service.FreshFulfilmentGroupService;
import com.manacommunity.api.fresh.security.FreshFulfilmentAccess;
import com.manacommunity.api.fresh.vendor.model.FreshVendorStaff;
import com.manacommunity.api.fresh.vendor.repository.FreshVendorStaffRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.vendor.commerce.repository.VendorProductRepository;
import com.manacommunity.api.vendor.entity.VmsVendor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@DisplayName("Who may see and finish a Fresh delivery")
class FreshDeliveryOwnershipTest {

    private static final LocalDate TODAY = LocalDate.now(ZoneId.of("Asia/Kolkata"));

    private final FreshFulfilmentGroupRepository groups = mock(FreshFulfilmentGroupRepository.class);
    private final CommerceOrderRepository orders = mock(CommerceOrderRepository.class);
    private final FreshVendorStaffRepository staff = mock(FreshVendorStaffRepository.class);
    private final OrderRefundService refunds = mock(OrderRefundService.class);
    private final FreshFulfilmentAccess access = new FreshFulfilmentAccess(staff);
    private final FreshFulfilmentGroupService service = new FreshFulfilmentGroupService(groups, mock(FreshFulfilmentItemRepository.class),
            orders, mock(CommerceOrderItemRepository.class), mock(VendorProductRepository.class),
            mock(FreshProductCatalogProfileRepository.class), access);
    private final FreshDeliveryLifecycleService lifecycle = new FreshDeliveryLifecycleService(orders, groups,
            mock(FreshFulfilmentItemRepository.class), mock(FreshDeliveryAttemptLogRepository.class), refunds, access);

    private final VmsVendor dairy = VmsVendor.builder().id(10L).businessName("Dairy").build();
    private final UserPrincipal dairyStaff = user(1L, 1L, "ROLE_VENDOR");
    private final UserPrincipal otherVendor = user(2L, 1L, "ROLE_VENDOR");
    private final UserPrincipal buyer = user(3L, 1L, "ROLE_RESIDENT");
    private final UserPrincipal neighbour = user(4L, 1L, "ROLE_RESIDENT");
    private final UserPrincipal admin = user(5L, 1L, "ROLE_ADMIN");
    private final UserPrincipal otherAdmin = user(6L, 2L, "ROLE_ADMIN");

    private CommerceOrder order;
    private FreshFulfilmentGroup group;

    private static UserPrincipal user(Long id, Long communityId, String role) {
        return new UserPrincipal(id, id + "@example.test", "x", List.of(new SimpleGrantedAuthority(role)), null, communityId);
    }

    @BeforeEach
    void setUp() {
        order = CommerceOrder.builder().id(50L).orderNumber("ORD-1").buyer(AppUser.builder().id(3L).fullName("Asha").build())
                .community(Community.builder().id(1L).build()).handoverOtp("111222").deliveryAddress("Tower B - 204")
                .estimatedDeliveryDate(TODAY).totalAmount(BigDecimal.TEN).paymentStatus("PAID").status(CommerceOrderStatus.CONFIRMED).build();
        group = FreshFulfilmentGroup.builder().id(7L).groupReference("G1").order(order).vendor(dairy).handoverOtp("333444")
                .qrCodeToken("QR-1").status(FulfilmentGroupStatus.PACKED).subtotalAmount(new BigDecimal("4")).items(new ArrayList<>()).build();
        group.getItems().add(FreshFulfilmentItem.builder().fulfilmentGroup(group).requestedQuantity(new BigDecimal("2.000"))
                .orderItem(CommerceOrderItem.builder().id(1L).title("Milk").build()).build());
        when(groups.findById(7L)).thenReturn(Optional.of(group));
        when(groups.findByOrderId(50L)).thenReturn(List.of(group));
        when(groups.findByVendorId(10L)).thenReturn(List.of(group));
        when(groups.findByVendorIdInAndStatusNot(Set.of(10L), FulfilmentGroupStatus.CANCELLED)).thenReturn(List.of(group));
        when(orders.findById(50L)).thenReturn(Optional.of(order));
        when(staff.existsByVendorIdAndUserIdAndIsActiveTrue(10L, 1L)).thenReturn(true);
        when(staff.findByUserIdAndIsActiveTrue(1L)).thenReturn(List.of(FreshVendorStaff.builder().vendor(dairy).build()));
    }

    private static UpdateFulfilmentGroupStatusRequest to(FulfilmentGroupStatus status) {
        return UpdateFulfilmentGroupStatusRequest.builder().status(status).build();
    }

    private static VerifyHandoverRequest code(String otp) {
        return VerifyHandoverRequest.builder().otp(otp).build();
    }

    @Test
    @DisplayName("A vendor is never sent the customer's code")
    void vendorNeverSeesTheCode() {
        assertThat(service.getFulfilmentGroupsByVendor(10L, dairyStaff).get(0).getHandoverOtp()).isNull();
        assertThat(service.getFulfilmentGroupById(7L, dairyStaff).getHandoverOtp()).isNull();
        assertThat(service.updateStatus(7L, to(FulfilmentGroupStatus.DISPATCHED), dairyStaff).getQrCodeToken()).isNull();
        assertThat(service.getMyDeliveries(dairyStaff).toString()).doesNotContain("333444").doesNotContain("111222").doesNotContain("QR-1");
        assertThat(service.getFulfilmentGroupById(7L, buyer).getHandoverOtp()).isEqualTo("333444");
    }

    @Test
    @DisplayName("Another vendor, a neighbour or another society's admin cannot see or change a delivery")
    void othersAreRefused() {
        for (UserPrincipal outsider : List.of(otherVendor, neighbour, otherAdmin)) {
            assertThatThrownBy(() -> service.getFulfilmentGroupById(7L, outsider)).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> service.getFulfilmentGroupsByOrder(50L, outsider)).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> service.updateStatus(7L, to(FulfilmentGroupStatus.DISPATCHED), outsider)).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> service.verifyHandover(7L, code("000000"), outsider)).isInstanceOf(AccessDeniedException.class);
            assertThat(service.getMyDeliveries(outsider)).isEmpty();
        }
        assertThatThrownBy(() -> service.updateStatus(7L, to(FulfilmentGroupStatus.DISPATCHED), buyer)).isInstanceOf(AccessDeniedException.class);
        assertThat(group.getStatus()).isEqualTo(FulfilmentGroupStatus.PACKED);
        assertThat(group.getFailedOtpAttempts()).isZero();
    }

    @Test
    @DisplayName("A vendor needs the customer's code to mark an order delivered; an admin can step in")
    void deliveredNeedsTheCode() {
        assertThatThrownBy(() -> service.updateStatus(7L, to(FulfilmentGroupStatus.DELIVERED), dairyStaff)).isInstanceOf(InvalidInputException.class);
        assertThat(service.updateStatus(7L, to(FulfilmentGroupStatus.DELIVERED), admin).getStatus()).isEqualTo(FulfilmentGroupStatus.DELIVERED);
    }

    @Test
    @DisplayName("The code the customer is shown works, and so does the group's own")
    void acceptsTheCodeTheCustomerSees() {
        assertThat(service.verifyHandover(7L, code("111222"), dairyStaff).getStatus()).isEqualTo(FulfilmentGroupStatus.DELIVERED);
        group.setStatus(FulfilmentGroupStatus.DISPATCHED);
        assertThat(service.verifyHandover(7L, code("333444"), dairyStaff).getStatus()).isEqualTo(FulfilmentGroupStatus.DELIVERED);
    }

    @Test
    @DisplayName("Five wrong codes lock the handover for 15 minutes, then the driver can try again")
    void locksAfterFive() {
        for (int i = 0; i < 4; i++) {
            assertThatThrownBy(() -> service.verifyHandover(7L, code("000000"), dairyStaff)).isInstanceOf(InvalidInputException.class);
        }
        assertThatThrownBy(() -> service.verifyHandover(7L, code("000000"), dairyStaff)).isInstanceOf(HandoverLockoutException.class);
        assertThatThrownBy(() -> service.verifyHandover(7L, code("111222"), dairyStaff)).isInstanceOf(HandoverLockoutException.class);
        assertThat(group.getHandoverLockedUntil()).isBetween(java.time.Instant.now().plusSeconds(14 * 60), java.time.Instant.now().plusSeconds(15 * 60));

        group.setHandoverLockedUntil(java.time.Instant.now().minusSeconds(1));
        group.setStatus(FulfilmentGroupStatus.DISPATCHED);
        assertThat(service.verifyHandover(7L, code("333444"), dairyStaff).getStatus()).isEqualTo(FulfilmentGroupStatus.DELIVERED);
        assertThat(group.getIsHandoverLocked()).isFalse();
        assertThat(group.getHandoverLockedUntil()).isNull();
    }

    @Test
    @DisplayName("Staff see what they need at the door, for deliveries due by today or finished today")
    void myDeliveries() {
        var delivery = service.getMyDeliveries(dairyStaff).get(0);
        assertThat(delivery.groupId()).isEqualTo(7L);
        assertThat(delivery.address()).isEqualTo("Tower B - 204");
        assertThat(delivery.customerName()).isEqualTo("Asha");
        assertThat(delivery.items()).isEqualTo("2 x Milk");

        order.setEstimatedDeliveryDate(TODAY.plusDays(1));
        assertThat(service.getMyDeliveries(dairyStaff)).isEmpty();
        order.setEstimatedDeliveryDate(TODAY);
        group.setStatus(FulfilmentGroupStatus.DELIVERED);
        group.setDeliveredAt(Instant.now());
        assertThat(service.getMyDeliveries(dairyStaff)).hasSize(1);
        group.setDeliveredAt(Instant.now().minus(3, ChronoUnit.DAYS));
        assertThat(service.getMyDeliveries(dairyStaff)).isEmpty();
    }

    @Test
    @DisplayName("Only the delivery's vendor or society can report it failed, and an order is refunded once")
    void failedDeliveries() {
        assertThatThrownBy(() -> lifecycle.markDeliveryFailed(otherVendor, 50L, 7L, true, 2, 15, "x")).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> lifecycle.markDeliveryFailed(dairyStaff, 50L, null, true, 2, 15, "x")).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> lifecycle.requireAdminFor(dairyStaff, 50L)).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(refunds);

        assertThatCodeRefundsOnce();
    }

    private void assertThatCodeRefundsOnce() {
        FreshDeliveryAttemptLogRepository log = mock(FreshDeliveryAttemptLogRepository.class);
        when(log.save(any())).thenAnswer(inv -> inv.getArgument(0));
        var withLog = new FreshDeliveryLifecycleService(orders, groups, mock(FreshFulfilmentItemRepository.class), log, refunds, access);
        withLog.markDeliveryFailed(dairyStaff, 50L, 7L, true, 1, 5, "Door locked");
        assertThat(order.getStatus()).isEqualTo(CommerceOrderStatus.REFUNDED);
        assertThat(group.getStatus()).isEqualTo(FulfilmentGroupStatus.CANCELLED);
        assertThatThrownBy(() -> withLog.markDeliveryFailed(dairyStaff, 50L, 7L, true, 1, 5, "again")).isInstanceOf(IllegalStateException.class);
        verify(refunds, times(1)).initiateRefund(any(), any(), any(), any(), any(), eq(BigDecimal.TEN), any());
    }

    private FreshDeliveryLifecycleService lifecycleWithLog() {
        FreshDeliveryAttemptLogRepository log = mock(FreshDeliveryAttemptLogRepository.class);
        when(log.save(any())).thenAnswer(inv -> inv.getArgument(0));
        return new FreshDeliveryLifecycleService(orders, groups, mock(FreshFulfilmentItemRepository.class), log, refunds, access);
    }

    private FreshFulfilmentGroup secondVendorsDelivery() {
        FreshFulfilmentGroup other = FreshFulfilmentGroup.builder().id(8L).groupReference("G2").order(order)
                .vendor(VmsVendor.builder().id(11L).build()).status(FulfilmentGroupStatus.DISPATCHED).subtotalAmount(new BigDecimal("6")).build();
        when(groups.findByOrderId(50L)).thenReturn(List.of(group, other));
        return other;
    }

    @Test
    @DisplayName("When one of two vendors fails, only that vendor's part is refunded and the order waits for the other")
    void sharedOrderRefundsOnlyItsPart() {
        FreshFulfilmentGroup other = secondVendorsDelivery();
        lifecycleWithLog().markDeliveryFailed(dairyStaff, 50L, 7L, true, 1, 5, "Door locked");

        verify(refunds).initiateRefund(any(), any(), any(), any(), any(), eq(new BigDecimal("4")), any());
        assertThat(order.getStatus()).isEqualTo(CommerceOrderStatus.CONFIRMED);

        other.setStatus(FulfilmentGroupStatus.DELIVERED);
        when(groups.findById(8L)).thenReturn(Optional.of(other));
        service.updateStatus(8L, to(FulfilmentGroupStatus.DELIVERED), admin);
        assertThat(order.getStatus()).isEqualTo(CommerceOrderStatus.PARTIAL);
    }

    @Test
    @DisplayName("Nothing is refunded for cash on delivery, which was never paid")
    void cashOnDeliveryIsNotRefunded() {
        order.setPaymentStatus("PENDING");
        lifecycleWithLog().markDeliveryFailed(dairyStaff, 50L, 7L, true, 1, 5, "Door locked");
        verifyNoInteractions(refunds);
        assertThat(order.getStatus()).isEqualTo(CommerceOrderStatus.CANCELLED);
    }

    @Test
    @DisplayName("The order is delivered once its last delivery is")
    void orderDeliveredWithItsLastDelivery() {
        FreshFulfilmentGroup other = secondVendorsDelivery();
        service.verifyHandover(7L, code("111222"), dairyStaff);
        assertThat(order.getStatus()).isEqualTo(CommerceOrderStatus.CONFIRMED);
        other.setStatus(FulfilmentGroupStatus.DELIVERED);
        group.setStatus(FulfilmentGroupStatus.PACKED);
        service.verifyHandover(7L, code("111222"), dairyStaff);
        assertThat(order.getStatus()).isEqualTo(CommerceOrderStatus.DELIVERED);
        assertThat(order.getActualDeliveryAt()).isNotNull();
    }
}
