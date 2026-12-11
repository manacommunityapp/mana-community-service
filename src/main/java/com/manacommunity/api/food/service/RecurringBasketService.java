package com.manacommunity.api.food.service;

import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.food.entity.RecurringBasket;
import com.manacommunity.api.food.entity.RecurringBasket.BasketFrequency;
import com.manacommunity.api.food.entity.RecurringBasket.BasketStatus;
import com.manacommunity.api.food.entity.RecurringBasketItem;
import com.manacommunity.api.food.repository.RecurringBasketItemRepository;
import com.manacommunity.api.food.repository.RecurringBasketRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class RecurringBasketService {

    private final RecurringBasketRepository basketRepo;
    private final RecurringBasketItemRepository itemRepo;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.commerce.core.repository.CommerceOrderRepository orderRepo;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.commerce.core.repository.CommerceOrderItemRepository orderItemRepo;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.user.repository.AppUserRepository userRepo;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.food.service.ProductStockService stockService;

    @Transactional
    public RecurringBasket createBasket(RecurringBasket basket, List<RecurringBasketItem> items) {
        basket.setStatus(BasketStatus.ACTIVE);
        basket.setCreatedAt(Instant.now());
        basket.setUpdatedAt(Instant.now());
        RecurringBasket saved = basketRepo.save(basket);
        items.forEach(item -> { item.setBasketId(saved.getId()); itemRepo.save(item); });
        return saved;
    }

    @Transactional
    public RecurringBasket updateBasket(Long basketId, Long userId, RecurringBasket updated, List<RecurringBasketItem> items) {
        RecurringBasket existing = basketRepo.findById(basketId).orElseThrow();
        if (!existing.getUserId().equals(userId)) throw new IllegalStateException("Not owner");
        existing.setName(updated.getName());
        existing.setFrequency(updated.getFrequency());
        existing.setNextOrderDate(updated.getNextOrderDate());
        existing.setUpdatedAt(Instant.now());
        itemRepo.deleteByBasketId(basketId);
        items.forEach(item -> { item.setBasketId(basketId); itemRepo.save(item); });
        return basketRepo.save(existing);
    }

    @Transactional
    public void pauseBasket(Long id) { updateStatus(id, BasketStatus.PAUSED); }

    @Transactional
    public void resumeBasket(Long id) { updateStatus(id, BasketStatus.ACTIVE); }

    @Transactional
    public void cancelBasket(Long id) { updateStatus(id, BasketStatus.CANCELLED); }

    private void updateStatus(Long id, BasketStatus status) {
        basketRepo.findById(id).ifPresent(b -> {
            AccessRules.requireOwnerOrOffice(b.getUserId(), b.getCommunityId(), "Basket");
            b.setStatus(status);
            b.setUpdatedAt(Instant.now());
            basketRepo.save(b);
        });
    }

    public List<RecurringBasket> getBaskets(Long userId) {
        return basketRepo.findByUserIdAndStatusNot(userId, BasketStatus.CANCELLED);
    }

    public List<RecurringBasketItem> getItems(Long basketId) {
        return itemRepo.findByBasketId(basketId);
    }

    @Scheduled(cron = "0 0 6 * * *")
    @Transactional
    public void processRecurringOrders() {
        LocalDate today = LocalDate.now();
        List<RecurringBasket> due = basketRepo.findByNextOrderDateAndStatus(today, BasketStatus.ACTIVE);
        for (RecurringBasket basket : due) {
            log.info("[RecurringBasket] Initiating order for basket={} user={}", basket.getId(), basket.getUserId());
            if (orderRepo != null && orderItemRepo != null && userRepo != null) {
                materializeRecurringOrder(basket, today);
            }
            // Advance next_order_date
            LocalDate next = switch (basket.getFrequency()) {
                case DAILY      -> today.plusDays(1);
                case WEEKLY     -> today.plusWeeks(1);
                case FORTNIGHTLY -> today.plusWeeks(2);
                case MONTHLY    -> today.plusMonths(1);
            };
            basket.setNextOrderDate(next);
            basket.setUpdatedAt(Instant.now());
            basketRepo.save(basket);
        }
        log.info("[RecurringBasket] Processed {} recurring baskets", due.size());
    }

    private void materializeRecurringOrder(RecurringBasket basket, LocalDate date) {
        String orderNum = "RB-" + date.format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE) + "-" + basket.getId();
        if (orderRepo.findByOrderNumber(orderNum).isPresent()) return;
        var buyer = userRepo.findById(basket.getUserId()).orElse(null);
        if (buyer == null || buyer.getCommunity() == null) return;

        List<RecurringBasketItem> items = itemRepo.findByBasketId(basket.getId());
        if (items.isEmpty()) return;

        java.math.BigDecimal total = java.math.BigDecimal.ZERO;
        List<com.manacommunity.api.commerce.core.model.CommerceOrderItem> orderItems = new java.util.ArrayList<>();
        for (RecurringBasketItem bi : items) {
            if (stockService != null && basket.getVendorId() != null
                    && !stockService.checkStock(basket.getVendorId(), bi.getProductId(), bi.getProductType())) {
                continue;
            }
            java.math.BigDecimal up = bi.getUnitPrice() != null ? bi.getUnitPrice() : java.math.BigDecimal.ZERO;
            java.math.BigDecimal line = up.multiply(java.math.BigDecimal.valueOf(bi.getQuantity()));
            total = total.add(line);
            orderItems.add(com.manacommunity.api.commerce.core.model.CommerceOrderItem.builder()
                    .productId(String.valueOf(bi.getProductId()))
                    .title(bi.getProductName() != null ? bi.getProductName() : "Recurring Item")
                    .unitPrice(up)
                    .quantity(bi.getQuantity())
                    .totalPrice(line)
                    .build());
        }
        if (orderItems.isEmpty()) return;

        var order = com.manacommunity.api.commerce.core.model.CommerceOrder.builder()
                .orderNumber(orderNum)
                .channel(com.manacommunity.api.commerce.core.model.CommerceChannel.MARKETPLACE)
                .buyer(buyer)
                .community(buyer.getCommunity())
                .channelReferenceId("RECURRING_BASKET")
                .status(com.manacommunity.api.commerce.core.model.CommerceOrderStatus.CONFIRMED)
                .subtotalAmount(total)
                .totalAmount(total)
                .estimatedDeliveryDate(date)
                .items(orderItems)
                .build();
        orderItems.forEach(i -> i.setOrder(order));
        var saved = orderRepo.save(order);
        orderItemRepo.saveAll(orderItems);
        log.info("[RecurringBasket] Materialized order {} for basket {}", saved.getOrderNumber(), basket.getId());
    }
}
