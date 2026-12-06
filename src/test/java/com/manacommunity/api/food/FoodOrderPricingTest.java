package com.manacommunity.api.food;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.food.entity.*;
import com.manacommunity.api.food.repository.*;
import com.manacommunity.api.food.service.FoodOrderPricing;
import com.manacommunity.api.food.service.FoodOrderService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FoodOrderPricingTest {

    private final FoodOrderRepository orders = mock(FoodOrderRepository.class);
    private final FoodOrderItemRepository orderItems = mock(FoodOrderItemRepository.class);
    private final FoodMenuItemRepository menu = mock(FoodMenuItemRepository.class);
    private final FoodHomeChefMenuRepository chefMenu = mock(FoodHomeChefMenuRepository.class);
    private final FoodOrderService service = new FoodOrderService(orders, orderItems,
            mock(FoodOrderTrackingRepository.class), mock(FoodOrderRatingRepository.class),
            mock(FoodGroupOrderRepository.class), mock(FoodGroupOrderParticipantRepository.class),
            mock(FoodOrderRefundRepository.class),
            new FoodOrderPricing(menu, mock(FoodMenuItemVariantRepository.class),
                    mock(FoodMenuItemAddonRepository.class), chefMenu));
    private final AppUser member = mock(AppUser.class);
    private final Community community = mock(Community.class);

    @BeforeEach
    void setUp() {
        when(community.getId()).thenReturn(1L);
        when(member.getCommunity()).thenReturn(community);
        when(member.getId()).thenReturn(10L);
        when(orders.save(any())).thenAnswer(call -> call.getArgument(0));
        FoodRestaurant restaurant = mock(FoodRestaurant.class);
        when(restaurant.getId()).thenReturn(4L);
        when(menu.findById(11L)).thenReturn(Optional.of(FoodMenuItem.builder().id(11L).restaurant(restaurant)
                .community(community).name("Thali").price(new BigDecimal("200")).discountedPrice(new BigDecimal("180"))
                .isAvailable(true).build()));
        when(chefMenu.findByChefIdAndActive(6L, true)).thenReturn(List.of(FoodHomeChefMenu.builder().id(21L)
                .community(community).name("Pongal").price(new BigDecimal("90")).build()));
    }

    @Test
    @DisplayName("prices and totals sent by the app have no effect")
    void tamperedPricesIgnored() {
        Map<String, Object> result = service.placeOrder(1L, Map.of("providerType", "RESTAURANT", "providerId", 4,
                "totalAmount", 1, "subtotal", 1, "discount", 500,
                "items", List.of(Map.of("itemId", 11, "quantity", 2, "unitPrice", 1, "totalPrice", 1))), member);

        assertThat((BigDecimal) result.get("totalAmount")).isEqualByComparingTo("360");
        assertThat((BigDecimal) result.get("discount")).isEqualByComparingTo("0");
        ArgumentCaptor<FoodOrderItem> line = ArgumentCaptor.forClass(FoodOrderItem.class);
        verify(orderItems).save(line.capture());
        assertThat(line.getValue().getUnitPrice()).isEqualByComparingTo("180");
    }

    @Test
    @DisplayName("an older app payload is priced by dish name; unknown dishes and bad quantities are refused")
    void olderPayloadAndRefusals() {
        Map<String, Object> result = service.placeOrder(1L, Map.of("restaurantId", "6", "totalAmount", 5,
                "items", List.of(Map.of("name", "Pongal", "qty", 3, "price", 1))), member);
        assertThat((BigDecimal) result.get("totalAmount")).isEqualByComparingTo("270");

        assertThatThrownBy(() -> service.placeOrder(1L, Map.of("restaurantId", "6",
                "items", List.of(Map.of("name", "Free feast", "qty", 1))), member))
                .isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> service.placeOrder(1L, Map.of("providerType", "RESTAURANT", "providerId", 4,
                "items", List.of(Map.of("itemId", 11, "quantity", -2))), member))
                .isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> service.placeOrder(1L, Map.of("providerType", "RESTAURANT", "providerId", 99,
                "items", List.of(Map.of("itemId", 11))), member))
                .isInstanceOf(InvalidInputException.class);
    }

    @Test
    @DisplayName("a refund is limited to the member's own order and its total")
    void refundLimits() {
        FoodOrderRefundRepository refunds = mock(FoodOrderRefundRepository.class);
        FoodOrderService withRefunds = new FoodOrderService(orders, orderItems, null, null, null, null, refunds, null);
        when(orders.findByIdAndCommunityId(5L, 1L)).thenReturn(Optional.of(FoodOrder.builder().user(member)
                .community(community).totalAmount(new BigDecimal("100")).build()));

        assertThatThrownBy(() -> withRefunds.requestRefund(1L, 10L, 5L, Map.of("amount", 5000)))
                .isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> withRefunds.requestRefund(1L, 11L, 5L, Map.of("amount", 10)))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(refunds, never()).save(any());
    }
}
