package com.manacommunity.api.fulfillment;

import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.api.commerce.core.repository.CommerceOrderRepository;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.fulfillment.controller.FulfillmentController;
import com.manacommunity.api.fulfillment.dto.FulfillmentDtos.AssignDeliveryRequest;
import com.manacommunity.api.fulfillment.dto.FulfillmentDtos.RecordEventRequest;
import com.manacommunity.api.fulfillment.entity.DeliveryAssignment;
import com.manacommunity.api.fulfillment.entity.OrderFulfillmentEvent;
import com.manacommunity.api.fulfillment.repository.DeliveryAssignmentRepository;
import com.manacommunity.api.fulfillment.repository.OrderFulfillmentEventRepository;
import com.manacommunity.api.fulfillment.service.FulfillmentService;
import com.manacommunity.api.fulfillment.service.OrderTrackingAccess;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.security.CommunityMembershipService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OrderTrackingAccessTest {

    private static final long SOCIETY = 7L;
    private static final long OTHER_SOCIETY = 8L;

    private final CommerceOrderRepository orders = mock(CommerceOrderRepository.class);
    private final OrderFulfillmentEventRepository events = mock(OrderFulfillmentEventRepository.class);
    private final DeliveryAssignmentRepository deliveries = mock(DeliveryAssignmentRepository.class);
    private final CommunityMembershipService membership = mock(CommunityMembershipService.class);
    private final OrderTrackingAccess access = new OrderTrackingAccess(orders, events, deliveries, membership);

    private final AppUser buyer = user(1L, "RESIDENT", SOCIETY);
    private final AppUser seller = user(2L, "RESIDENT", SOCIETY);
    private final AppUser courier = user(3L, "RESIDENT", SOCIETY);
    private final AppUser office = user(4L, "ADMIN", SOCIETY);
    private final AppUser neighbour = user(5L, "RESIDENT", SOCIETY);
    private final AppUser otherOffice = user(6L, "ADMIN", OTHER_SOCIETY);

    @BeforeEach
    void setUp() {
        Community society = new Community();
        society.setId(SOCIETY);
        when(orders.findByOrderNumber("ORD-1")).thenReturn(Optional.of(
                CommerceOrder.builder().orderNumber("ORD-1").buyer(buyer).seller(seller).community(society).build()));
        when(deliveries.findTopByOrderIdOrderByCreatedAtDesc("ORD-1")).thenReturn(Optional.of(
                DeliveryAssignment.builder().orderId("ORD-1").deliveryPersonId(courier.getId()).build()));
        // Each user belongs to their own society only.
        when(membership.isUserAuthorizedForCommunity(anyLong(), anyLong())).thenAnswer(call -> {
            long userId = call.getArgument(0);
            long societyId = call.getArgument(1);
            return societyId == (userId == otherOffice.getId() ? OTHER_SOCIETY : SOCIETY);
        });
    }

    @Test
    void thoseInvolvedAndTheOfficeCanSeeAnOrder() {
        for (AppUser user : List.of(buyer, seller, courier, office)) {
            assertThat(access.of(user, "ORD-1").canView()).as("user %d", user.getId()).isTrue();
        }
    }

    @Test
    void aNeighbourOrAnotherSocietysOfficeCannot() {
        assertThat(access.of(neighbour, "ORD-1").canView()).isFalse();
        assertThat(access.of(otherOffice, "ORD-1").canView()).isFalse();
        assertThatThrownBy(() -> access.requireView(neighbour, "ORD-1")).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void theBuyerCanWatchButNotChangeAnything() {
        assertThat(access.of(buyer, "ORD-1").canAddProgress()).isFalse();
        assertThat(access.of(buyer, "ORD-1").canChooseDelivery()).isFalse();
    }

    @Test
    void theDeliveryPersonAddsProgressButDoesNotChooseWhoDelivers() {
        assertThat(access.of(courier, "ORD-1").canAddProgress()).isTrue();
        assertThat(access.of(courier, "ORD-1").canChooseDelivery()).isFalse();
        assertThat(access.of(seller, "ORD-1").canChooseDelivery()).isTrue();
        assertThat(access.of(office, "ORD-1").canChooseDelivery()).isTrue();
    }

    @Test
    void anOrderKnownOnlyFromItsTrackingBelongsToTheSocietyThatStartedIt() {
        when(events.findByOrderIdOrderByOccurredAtAsc("OLD-1")).thenReturn(List.of(
                OrderFulfillmentEvent.builder().orderId("OLD-1").communityId(SOCIETY).build(),
                OrderFulfillmentEvent.builder().orderId("OLD-1").communityId(OTHER_SOCIETY).build()));

        assertThat(access.of(office, "OLD-1").canView()).isTrue();
        assertThat(access.of(otherOffice, "OLD-1").canView()).isFalse();
        assertThat(access.of(neighbour, "OLD-1").canView()).isFalse();
    }

    @Test
    void onlyAnOfficeCanStartTrackingForAnOrderNothingIsKnownAbout() {
        assertThat(access.of(office, "NEW-1").canAddProgress()).isTrue();
        assertThat(access.of(neighbour, "NEW-1").canAddProgress()).isFalse();
    }

    @Test
    void refusedRequestsReadAndChangeNothing() {
        FulfillmentService tracking = mock(FulfillmentService.class);
        LoggedInUserService loggedIn = mock(LoggedInUserService.class);
        when(loggedIn.resolve(any())).thenReturn(neighbour);
        FulfillmentController controller = new FulfillmentController(tracking, access, loggedIn);

        assertThatThrownBy(() -> controller.getTimeline("ORD-1", null)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> controller.getCurrentStatus("ORD-1", null)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> controller.getDeliveryAssignment("ORD-1", null)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> controller.recordEvent("ORD-1", null,
                new RecordEventRequest("GENERIC", "DELIVERED", null, null, null, null, null)))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> controller.assignDelivery("ORD-1", null,
                new AssignDeliveryRequest(5L, "Someone", "000", null)))
                .isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(tracking);
    }

    @Test
    void progressIsRecordedAgainstTheOrdersSocietyWithTheRoleWorkedOutHere() {
        FulfillmentService tracking = mock(FulfillmentService.class);
        LoggedInUserService loggedIn = mock(LoggedInUserService.class);
        when(loggedIn.resolve(any())).thenReturn(seller);

        new FulfillmentController(tracking, access, loggedIn).recordEvent("ORD-1", null,
                new RecordEventRequest("GENERIC", "READY", null, "ADMIN", null, null, null));

        verify(tracking).recordEvent("ORD-1", "GENERIC", SOCIETY, "READY", seller.getId(), "SELLER", null);
    }

    private static AppUser user(long id, String role, long societyId) {
        AppUser user = new AppUser();
        user.setId(id);
        user.setRole(role);
        Community society = new Community();
        society.setId(societyId);
        user.setCommunity(society);
        return user;
    }
}
