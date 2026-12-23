package com.manacommunity.api.freshkitchen.service;

import com.manacommunity.api.commerce.core.model.CommerceChannel;
import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.api.commerce.core.model.CommerceOrderItem;
import com.manacommunity.api.commerce.core.model.CommerceOrderStatus;
import com.manacommunity.api.commerce.core.model.CommerceWallet;
import com.manacommunity.api.commerce.core.model.CommerceWalletTransaction;
import com.manacommunity.api.commerce.core.repository.CommerceOrderRepository;
import com.manacommunity.api.commerce.core.repository.CommerceWalletRepository;
import com.manacommunity.api.commerce.core.repository.CommerceWalletTransactionRepository;
import com.manacommunity.api.commerce.core.service.CommerceNotificationService;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.freshkitchen.dto.BasketItemRequest;
import com.manacommunity.api.freshkitchen.dto.DailyBasketDto;
import com.manacommunity.api.freshkitchen.dto.DailyBasketItemDto;
import com.manacommunity.api.freshkitchen.dto.DeliveryPassDto;
import com.manacommunity.api.freshkitchen.dto.HandoverVerifyRequest;
import com.manacommunity.api.freshkitchen.dto.VacationPauseRequest;
import com.manacommunity.api.freshkitchen.model.*;
import com.manacommunity.api.freshkitchen.repository.DailyBasketItemRepository;
import com.manacommunity.api.freshkitchen.repository.DailyBasketRepository;
import com.manacommunity.api.freshkitchen.repository.FreshFoodProductConfigRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class DailyBasketService {

    private final DailyBasketRepository basketRepository;
    private final DailyBasketItemRepository basketItemRepository;
    private final FreshFoodProductConfigRepository productConfigRepository;
    private final AppUserRepository userRepository;
    private final CommunityRepository communityRepository;
    private final CommerceOrderRepository commerceOrderRepository;
    private final CommerceWalletRepository commerceWalletRepository;
    private final CommerceWalletTransactionRepository commerceWalletTransactionRepository;
    private final VendorProductionCapacityService capacityService;
    private final CommerceNotificationService notificationService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.freshkitchen.repository.FreshSubscriptionPauseRepository pauseRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.freshkitchen.repository.FreshSubscriptionTemplateRepository templateRepository;

    private final SecureRandom secureRandom = new SecureRandom();

    @Transactional
    public DailyBasketDto getOrCreateUserBasket(Long userId, Long communityId) {
        DailyBasket basket = basketRepository.findByUserIdAndCommunityId(userId, communityId)
                .orElseGet(() -> {
                    AppUser user = userRepository.findById(userId)
                            .orElseThrow(() -> new ResourceNotFoundException("AppUser", userId));
                    Community community = communityRepository.findById(communityId)
                            .orElseThrow(() -> new ResourceNotFoundException("Community", communityId));

                    String defaultAddress = (user.getFlatNo() != null ? "Flat " + user.getFlatNo() : "")
                            + (user.getTower() != null ? ", Tower " + user.getTower() : "")
                            + (user.getBlock() != null ? ", Block " + user.getBlock() : "");
                    if (defaultAddress.isBlank()) {
                        defaultAddress = "Community Resident Doorstep";
                    }

                    DailyBasket newBasket = DailyBasket.builder()
                            .user(user)
                            .community(community)
                            .isActive(true)
                            .isPaused(false)
                            .deliverySlot("MORNING_06_00_07_00")
                            .deliveryAddress(defaultAddress)
                            .build();
                    return basketRepository.save(newBasket);
                });

        return DailyBasketDto.fromEntity(basket);
    }

    @Transactional
    public DailyBasketDto updateBasketConfig(Long userId, Long communityId, DailyBasketDto dto) {
        DailyBasket basket = basketRepository.findByUserIdAndCommunityId(userId, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("DailyBasket for user " + userId + " and community " + communityId));

        if (dto.getDeliverySlot() != null) {
            basket.setDeliverySlot(dto.getDeliverySlot());
        }
        if (dto.getDeliveryAddress() != null) {
            basket.setDeliveryAddress(dto.getDeliveryAddress());
        }
        if (dto.getNotes() != null) {
            basket.setNotes(dto.getNotes());
        }
        if (dto.getIsActive() != null) {
            basket.setIsActive(dto.getIsActive());
        }

        basket = basketRepository.save(basket);
        return DailyBasketDto.fromEntity(basket);
    }

    @Transactional
    public DailyBasketItemDto addItem(Long userId, Long communityId, BasketItemRequest request) {
        DailyBasket basket = basketRepository.findByUserIdAndCommunityId(userId, communityId)
                .orElseGet(() -> {
                    getOrCreateUserBasket(userId, communityId);
                    return basketRepository.findByUserIdAndCommunityId(userId, communityId).orElseThrow();
                });

        FreshFoodProductConfig config = productConfigRepository.findByProductId(request.getProductId())
                .orElse(null);

        String productName = config != null ? config.getName() : request.getProductName();
        if (productName == null || productName.isBlank()) {
            productName = request.getProductId();
        }

        BigDecimal unitPrice = config != null ? config.getUnitPrice() : (request.getUnitPrice() != null ? request.getUnitPrice() : BigDecimal.ZERO);
        FoodCategory category = config != null ? config.getCategory() : (request.getCategory() != null ? request.getCategory() : FoodCategory.BATTER);
        ExecutionMode mode = config != null ? config.getExecutionMode() : (request.getExecutionMode() != null ? request.getExecutionMode() : ExecutionMode.DAILY_BASKET);

        DailyBasketItem item = DailyBasketItem.builder()
                .basket(basket)
                .productId(request.getProductId())
                .productName(productName)
                .quantity(request.getQuantity() != null ? request.getQuantity() : 1)
                .unitPrice(unitPrice)
                .category(category)
                .executionMode(mode)
                .mon(request.getMon() != null ? request.getMon() : true)
                .tue(request.getTue() != null ? request.getTue() : true)
                .wed(request.getWed() != null ? request.getWed() : true)
                .thu(request.getThu() != null ? request.getThu() : true)
                .fri(request.getFri() != null ? request.getFri() : true)
                .sat(request.getSat() != null ? request.getSat() : true)
                .sun(request.getSun() != null ? request.getSun() : true)
                .specialInstructions(request.getSpecialInstructions())
                .isActive(true)
                .build();

        item.syncDaysOfWeekString();
        item = basketItemRepository.save(item);
        return DailyBasketItemDto.fromEntity(item);
    }

    @Transactional
    public DailyBasketItemDto updateItem(Long userId, Long communityId, Long itemId, BasketItemRequest request) {
        DailyBasket basket = basketRepository.findByUserIdAndCommunityId(userId, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("DailyBasket for user " + userId));

        DailyBasketItem item = basketItemRepository.findByIdAndBasketId(itemId, basket.getId())
                .orElseThrow(() -> new ResourceNotFoundException("DailyBasketItem", itemId));

        if (request.getQuantity() != null) {
            item.setQuantity(request.getQuantity());
        }
        if (request.getMon() != null) item.setMon(request.getMon());
        if (request.getTue() != null) item.setTue(request.getTue());
        if (request.getWed() != null) item.setWed(request.getWed());
        if (request.getThu() != null) item.setThu(request.getThu());
        if (request.getFri() != null) item.setFri(request.getFri());
        if (request.getSat() != null) item.setSat(request.getSat());
        if (request.getSun() != null) item.setSun(request.getSun());
        if (request.getSpecialInstructions() != null) item.setSpecialInstructions(request.getSpecialInstructions());

        item.syncDaysOfWeekString();
        item = basketItemRepository.save(item);
        return DailyBasketItemDto.fromEntity(item);
    }

    @Transactional
    public void removeItem(Long userId, Long communityId, Long itemId) {
        DailyBasket basket = basketRepository.findByUserIdAndCommunityId(userId, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("DailyBasket for user " + userId));

        DailyBasketItem item = basketItemRepository.findByIdAndBasketId(itemId, basket.getId())
                .orElseThrow(() -> new ResourceNotFoundException("DailyBasketItem", itemId));

        basketItemRepository.delete(item);
    }

    @Transactional
    public DailyBasketDto pauseBasket(Long userId, Long communityId, VacationPauseRequest request) {
        DailyBasket basket = basketRepository.findByUserIdAndCommunityId(userId, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("DailyBasket for user " + userId));

        if (request.getPauseStartDate() == null || request.getPauseEndDate() == null) {
            throw new InvalidInputException("Both pauseStartDate and pauseEndDate are required");
        }
        if (request.getPauseEndDate().isBefore(request.getPauseStartDate())) {
            throw new InvalidInputException("pauseEndDate cannot be before pauseStartDate");
        }

        int pausedDays = (int) java.time.temporal.ChronoUnit.DAYS.between(request.getPauseStartDate(), request.getPauseEndDate()) + 1;
        basket.setIsPaused(true);
        basket.setPauseStartDate(request.getPauseStartDate());
        basket.setPauseEndDate(request.getPauseEndDate());
        if (basket.getPrepaidEndDate() != null) {
            basket.setPrepaidEndDate(basket.getPrepaidEndDate().plusDays(pausedDays));
        }
        basket.setPausedCreditDays((basket.getPausedCreditDays() != null ? basket.getPausedCreditDays() : 0) + pausedDays);
        basket = basketRepository.save(basket);

        if (pauseRepository != null) {
            pauseRepository.save(com.manacommunity.api.freshkitchen.model.FreshSubscriptionPause.builder()
                    .basket(basket)
                    .userId(userId)
                    .pauseFrom(request.getPauseStartDate())
                    .pauseUntil(request.getPauseEndDate())
                    .reason(request.getReason())
                    .extendedDays(pausedDays)
                    .status("ACTIVE")
                    .build());
        }

        log.info("Daily basket {} paused from {} to {} for user {}", basket.getId(),
                request.getPauseStartDate(), request.getPauseEndDate(), userId);
        return DailyBasketDto.fromEntity(basket);
    }

    @Transactional
    public DailyBasketDto skipNextDelivery(Long userId, Long communityId, LocalDate skipDate) {
        DailyBasket basket = basketRepository.findByUserIdAndCommunityId(userId, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("DailyBasket for user " + userId));
        LocalDate target = skipDate != null ? skipDate : LocalDate.now().plusDays(1);
        basket.setSkipNextDate(target);
        if (basket.getPrepaidEndDate() != null) {
            basket.setPrepaidEndDate(basket.getPrepaidEndDate().plusDays(1));
        }
        basket.setPausedCreditDays((basket.getPausedCreditDays() != null ? basket.getPausedCreditDays() : 0) + 1);
        basket = basketRepository.save(basket);
        return DailyBasketDto.fromEntity(basket);
    }

    public List<com.manacommunity.api.freshkitchen.model.FreshSubscriptionTemplate> getSubscriptionTemplates() {
        return templateRepository != null ? templateRepository.findByIsActiveTrueOrderByPriceAsc() : List.of();
    }

    @Transactional
    public DailyBasketDto subscribeToTemplate(Long userId, Long communityId, String templateCode) {
        if (templateRepository == null) {
            throw new IllegalStateException("Subscription templates not configured.");
        }
        var template = templateRepository.findByTemplateCode(templateCode)
                .orElseThrow(() -> new ResourceNotFoundException("FreshSubscriptionTemplate", templateCode));
        DailyBasket basket = basketRepository.findByUserIdAndCommunityId(userId, communityId)
                .orElseGet(() -> {
                    DailyBasketDto created = getOrCreateUserBasket(userId, communityId);
                    return basketRepository.findById(created.getId()).orElseThrow();
                });
        basket.setSubscriptionTemplateId(template.getId());
        basket.setFrequency(template.getFrequency());
        if (basket.getPrepaidEndDate() == null) {
            basket.setPrepaidEndDate(LocalDate.now().plusDays(30));
        }
        basket = basketRepository.save(basket);
        return DailyBasketDto.fromEntity(basket);
    }

    public List<com.manacommunity.api.freshkitchen.model.FreshSubscriptionPause> getPauseHistory(Long userId, Long communityId) {
        DailyBasket basket = basketRepository.findByUserIdAndCommunityId(userId, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("DailyBasket for user " + userId));
        return pauseRepository != null ? pauseRepository.findByBasketIdOrderByCreatedAtDesc(basket.getId()) : List.of();
    }

    @Transactional
    public DailyBasketDto resumeBasket(Long userId, Long communityId) {
        DailyBasket basket = basketRepository.findByUserIdAndCommunityId(userId, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("DailyBasket for user " + userId));

        basket.setIsPaused(false);
        basket.setPauseStartDate(null);
        basket.setPauseEndDate(null);
        basket = basketRepository.save(basket);

        log.info("Daily basket {} resumed for user {}", basket.getId(), userId);
        return DailyBasketDto.fromEntity(basket);
    }

    /**
     * 10:00 PM Nightly Engine:
     * Generates authoritative CommerceOrder rows for active baskets eligible on targetDate.
     * Uses deterministic occurrence key `DB-YYYYMMDD-{basketId}` to ensure idempotent once-and-only-once execution.
     */
    @Transactional
    public int generateDailyOrders(LocalDate targetDate) {
        LocalDate date = targetDate != null ? targetDate : LocalDate.now().plusDays(1);
        DayOfWeek dow = date.getDayOfWeek();
        String dateFormatted = date.format(DateTimeFormatter.BASIC_ISO_DATE);

        List<DailyBasket> baskets = basketRepository.findByIsActiveTrue();
        int ordersGenerated = 0;

        for (DailyBasket basket : baskets) {
            // Auto-resume if vacation pause window has elapsed
            if (Boolean.TRUE.equals(basket.getIsPaused()) && basket.getPauseEndDate() != null
                    && date.isAfter(basket.getPauseEndDate())) {
                basket.setIsPaused(false);
                basket.setPauseStartDate(null);
                basket.setPauseEndDate(null);
                basketRepository.save(basket);
            }
            if (basket.isPausedOn(date)) {
                log.debug("Basket {} is paused on date {}. Skipping order generation.", basket.getId(), date);
                continue;
            }
            if (basket.getSkipNextDate() != null && basket.getSkipNextDate().equals(date)) {
                log.debug("Basket {} has one-time skipNextDate on {}. Skipping order generation.", basket.getId(), date);
                continue;
            }

            List<DailyBasketItem> eligibleItems = basket.getItems().stream()
                    .filter(item -> Boolean.TRUE.equals(item.getIsActive()))
                    .filter(item -> item.isActiveOnDay(dow))
                    .toList();

            if (eligibleItems.isEmpty()) {
                continue;
            }

            // Deterministic order number for idempotent duplicate protection
            String orderNum = "DB-" + dateFormatted + "-" + basket.getId();
            if (commerceOrderRepository.findByOrderNumber(orderNum).isPresent()) {
                log.debug("Order {} for basket {} on {} already generated. Skipping.", orderNum, basket.getId(), date);
                continue;
            }

            BigDecimal subtotal = BigDecimal.ZERO;
            List<CommerceOrderItem> orderItems = new ArrayList<>();

            CommerceOrder order = CommerceOrder.builder()
                    .orderNumber(orderNum)
                    .channel(CommerceChannel.FOOD_DELIVERY)
                    .buyer(basket.getUser())
                    .community(basket.getCommunity())
                    .vendorId("VND-FRESH-KITCHEN")
                    .vendorName("Mana Fresh Kitchen")
                    .channelReferenceId(String.valueOf(basket.getId()))
                    .status(CommerceOrderStatus.CONFIRMED)
                    .subtotalAmount(BigDecimal.ZERO)
                    .totalAmount(BigDecimal.ZERO)
                    .savingsAmount(BigDecimal.ZERO)
                    .paymentMethod("CASHFREE_SUBSCRIPTION")
                    .paymentStatus("INITIATED")
                    .fulfillmentType("DOORSTEP")
                    .deliveryAddress(basket.getDeliveryAddress() != null ? basket.getDeliveryAddress() : "Community Doorstep")
                    .pickupSlot(basket.getDeliverySlot())
                    .estimatedDeliveryDate(date)
                    .handoverOtp(String.format("%06d", secureRandom.nextInt(900000) + 100000))
                    .qrToken("TKN-DB-" + basket.getId() + "-" + dateFormatted + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                    .isEscrowLocked(true)
                    .build();

            for (DailyBasketItem item : eligibleItems) {
                // Check and reserve vendor production capacity
                capacityService.checkAndReserveAnyCapacity(item.getProductId(), date, item.getQuantity());

                BigDecimal unitPrice = item.getUnitPrice() != null ? item.getUnitPrice() : BigDecimal.ZERO;
                BigDecimal lineTotal = unitPrice.multiply(BigDecimal.valueOf(item.getQuantity()));
                subtotal = subtotal.add(lineTotal);

                CommerceOrderItem orderItem = CommerceOrderItem.builder()
                        .order(order)
                        .productId(item.getProductId())
                        .sku("SKU-" + item.getProductId())
                        .title(item.getProductName())
                        .unitPrice(unitPrice)
                        .quantity(item.getQuantity())
                        .totalPrice(lineTotal)
                        .build();

                orderItems.add(orderItem);
            }

            order.setSubtotalAmount(subtotal);
            order.setTotalAmount(subtotal);
            order.setItems(orderItems);

            // Auto-debit resident's CommerceWallet if sufficient balance exists.
            // Use PESSIMISTIC_WRITE lock to prevent concurrent double-spend.
            Optional<CommerceWallet> walletOpt = commerceWalletRepository
                    .findByUserIdAndCommunityIdWithLock(basket.getUser().getId(), basket.getCommunity().getId());

            if (walletOpt.isPresent() && walletOpt.get().getBalance().compareTo(subtotal) >= 0) {
                CommerceWallet wallet = walletOpt.get();
                wallet.setBalance(wallet.getBalance().subtract(subtotal));
                commerceWalletRepository.save(wallet);

                commerceWalletTransactionRepository.save(CommerceWalletTransaction.builder()
                        .wallet(wallet)
                        .txnRef("TXN-DB-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                        .txnType("PAYMENT")
                        .amount(subtotal.negate())
                        .balanceAfter(wallet.getBalance())
                        .referenceId(orderNum)
                        .description("Daily Basket Auto-debit: " + orderNum)
                        .build());

                order.setPaymentMethod("COMMERCE_WALLET");
                order.setPaymentStatus("PAID");
                order.setIsEscrowLocked(true);
                log.info("Auto-debited ₹{} from wallet for order {}", subtotal, orderNum);
            } else {
                // Not confirmed until paid: dispatch only sends CONFIRMED orders, and an unpaid
                // basket still unpaid at dispatch time is cancelled.
                order.setStatus(CommerceOrderStatus.PENDING);
                order.setPaymentMethod("CASHFREE_SUBSCRIPTION");
                order.setPaymentStatus("PENDING_PAYMENT");
                order.setIsEscrowLocked(false);
                log.info("Insufficient wallet balance for order {}. Awaiting payment.", orderNum);
            }

            CommerceOrder saved = commerceOrderRepository.save(order);
            ordersGenerated++;
            log.info("Generated Daily Basket CommerceOrder {} for basket {} total ₹{}", orderNum, basket.getId(), subtotal);
            if ("PAID".equals(saved.getPaymentStatus())) {
                notificationService.notifyOrderConfirmed(saved);
            } else {
                notificationService.notifyDailyBasketUnpaid(saved);
            }
        }

        return ordersGenerated;
    }

    @Transactional(readOnly = true)
    public DeliveryPassDto getTodayDeliveryPass(Long userId, Long communityId, LocalDate date) {
        LocalDate queryDate = date != null ? date : LocalDate.now();
        List<CommerceOrder> orders = commerceOrderRepository.findByBuyerIdOrderByCreatedAtDesc(userId);

        // Find today's daily basket order
        Optional<CommerceOrder> todayOrder = orders.stream()
                .filter(o -> o.getOrderNumber() != null && o.getOrderNumber().startsWith("DB-"))
                .filter(o -> queryDate.equals(o.getEstimatedDeliveryDate()))
                .findFirst();

        // Otherwise: an order on its way, or an upcoming one still waiting for payment
        // (after the 10 PM run, so the resident can pay for tomorrow's basket tonight).
        Optional<CommerceOrder> pass = todayOrder.isPresent() ? todayOrder : orders.stream()
                .filter(o -> o.getOrderNumber() != null && o.getOrderNumber().startsWith("DB-"))
                .filter(o -> o.getStatus() == CommerceOrderStatus.CONFIRMED
                        || o.getStatus() == CommerceOrderStatus.OUT_FOR_DELIVERY
                        || (o.getStatus() == CommerceOrderStatus.PENDING
                                && "PENDING_PAYMENT".equalsIgnoreCase(o.getPaymentStatus())
                                && o.getEstimatedDeliveryDate() != null
                                && !o.getEstimatedDeliveryDate().isBefore(queryDate)))
                .findFirst();

        return pass.map(o -> {
            DeliveryPassDto dto = DeliveryPassDto.fromEntity(o);
            if (!isHandoverAllowed(o)) {
                // No handover code for a basket that is unpaid, cancelled or already delivered.
                dto.setHandoverOtp(null);
                dto.setQrToken(null);
            }
            return dto;
        }).orElse(null);
    }

    @Transactional(readOnly = true)
    public DeliveryPassDto lookupOrderByTokenOrNumber(String tokenOrNumber) {
        if (tokenOrNumber == null || tokenOrNumber.isBlank()) {
            throw new InvalidInputException("Order number or QR token is required for lookup");
        }

        Optional<CommerceOrder> orderOpt = tokenOrNumber.startsWith("TKN-")
                ? commerceOrderRepository.findByQrToken(tokenOrNumber)
                : commerceOrderRepository.findByOrderNumber(tokenOrNumber);

        if (orderOpt.isEmpty()) {
            orderOpt = commerceOrderRepository.findByQrToken(tokenOrNumber);
            if (orderOpt.isEmpty()) {
                orderOpt = commerceOrderRepository.findByOrderNumber(tokenOrNumber);
            }
        }

        DeliveryPassDto dto = orderOpt
                .map(DeliveryPassDto::fromEntity)
                .orElseThrow(() -> new ResourceNotFoundException("CommerceOrder", tokenOrNumber));
        // Security: Never expose the handover OTP to the runner lookup endpoint.
        // The OTP is only revealed to the buyer via getTodayDeliveryPass().
        dto.setHandoverOtp(null);
        return dto;
    }

    @Transactional
    public DeliveryPassDto verifyDeliveryHandover(HandoverVerifyRequest request) {
        if ((request.getQrToken() == null || request.getQrToken().isBlank()) &&
            (request.getOrderNumber() == null || request.getOrderNumber().isBlank())) {
            throw new InvalidInputException("Either QR token or order number must be provided for delivery verification");
        }

        CommerceOrder order = null;
        if (request.getQrToken() != null && !request.getQrToken().isBlank()) {
            order = commerceOrderRepository.findByQrToken(request.getQrToken().trim()).orElse(null);
        }
        if (order == null && request.getOrderNumber() != null && !request.getOrderNumber().isBlank()) {
            order = commerceOrderRepository.findByOrderNumber(request.getOrderNumber().trim()).orElse(null);
        }

        if (order == null) {
            throw new ResourceNotFoundException("Active Delivery Order", request.getQrToken() != null ? request.getQrToken() : request.getOrderNumber());
        }

        // Security: Delivery MUST be verified by either the correct OTP or the matching QR token.
        // A missing or null value for BOTH is an explicit bypass attempt — reject it.
        boolean otpMatch = request.getHandoverOtp() != null
                && !request.getHandoverOtp().isBlank()
                && order.getHandoverOtp() != null
                && order.getHandoverOtp().trim().equals(request.getHandoverOtp().trim());
        boolean qrMatch = request.getQrToken() != null
                && !request.getQrToken().isBlank()
                && order.getQrToken() != null
                && order.getQrToken().trim().equals(request.getQrToken().trim());
        if (!otpMatch && !qrMatch) {
            throw new InvalidInputException(
                    "Delivery verification failed: a valid 6-digit OTP or matching QR token must be provided.");
        }
        if (!isHandoverAllowed(order)) {
            throw new InvalidInputException("This order cannot be handed over: it is "
                    + ("PENDING_PAYMENT".equals(order.getPaymentStatus()) ? "not paid" : order.getStatus().name().toLowerCase().replace('_', ' '))
                    + ".");
        }

        order.setStatus(CommerceOrderStatus.DELIVERED);
        order.setIsEscrowLocked(false);
        order.setActualDeliveryAt(LocalDateTime.now());
        if (request.getRunnerNotes() != null && !request.getRunnerNotes().isBlank()) {
            order.setVendorNotes((order.getVendorNotes() != null ? order.getVendorNotes() + " | " : "") + request.getRunnerNotes());
        }

        CommerceOrder saved = commerceOrderRepository.save(order);
        log.info("Morning daily basket order {} successfully DELIVERED and escrow unlocked via runner handover.", saved.getOrderNumber());
        notificationService.notifyMorningHandoverVerified(saved);

        return DeliveryPassDto.fromEntity(saved);
    }

    @Transactional(readOnly = true)
    public void sendNightlyCutoffReminders(LocalDate tomorrow) {
        DayOfWeek dow = tomorrow.getDayOfWeek();
        List<DailyBasket> baskets = basketRepository.findByIsActiveTrue();
        for (DailyBasket basket : baskets) {
            if (basket.isPausedOn(tomorrow) || basket.getUser() == null) {
                continue;
            }
            boolean hasItems = basket.getItems().stream()
                    .filter(item -> Boolean.TRUE.equals(item.getIsActive()))
                    .anyMatch(item -> item.isActiveOnDay(dow));
            if (!hasItems) {
                continue;
            }
            BigDecimal due = basket.getItems().stream()
                    .filter(item -> Boolean.TRUE.equals(item.getIsActive()))
                    .filter(item -> item.isActiveOnDay(dow))
                    .map(item -> (item.getUnitPrice() != null ? item.getUnitPrice() : BigDecimal.ZERO)
                            .multiply(BigDecimal.valueOf(item.getQuantity() != null ? item.getQuantity() : 0)))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal balance = basket.getCommunity() == null ? BigDecimal.ZERO
                    : commerceWalletRepository.findByUserIdAndCommunityId(basket.getUser().getId(), basket.getCommunity().getId())
                            .map(CommerceWallet::getBalance).orElse(BigDecimal.ZERO);
            if (due.signum() > 0 && balance.compareTo(due) < 0) {
                notificationService.notifyDailyBasketLowBalance(basket.getUser().getId(),
                        basket.getCommunity() != null ? basket.getCommunity().getId() : null, due, balance);
            } else {
                notificationService.notifyNightlyBasketCutoffReminder(basket.getUser().getId(), basket.getDeliverySlot());
            }
        }
    }

    @Transactional
    public int dispatchMorningOrders(LocalDate today) {
        List<CommerceOrder> orders = commerceOrderRepository.findAll().stream()
                .filter(o -> o.getOrderNumber() != null && o.getOrderNumber().startsWith("DB-"))
                .filter(o -> today.equals(o.getEstimatedDeliveryDate()))
                .filter(o -> o.getStatus() == CommerceOrderStatus.CONFIRMED)
                .toList();

        for (CommerceOrder order : orders) {
            order.setStatus(CommerceOrderStatus.OUT_FOR_DELIVERY);
            commerceOrderRepository.save(order);
            notificationService.notifyMorningOutForDeliveryWithPin(order);
        }

        List<CommerceOrder> unpaid = commerceOrderRepository.findAll().stream()
                .filter(o -> o.getOrderNumber() != null && o.getOrderNumber().startsWith("DB-"))
                .filter(o -> today.equals(o.getEstimatedDeliveryDate()))
                .filter(o -> o.getStatus() == CommerceOrderStatus.PENDING)
                .filter(o -> !"PAID".equalsIgnoreCase(o.getPaymentStatus()))
                .toList();
        for (CommerceOrder order : unpaid) {
            // The kitchen held capacity for this basket at 10 PM; it will not be made.
            if (order.getItems() != null) {
                for (CommerceOrderItem item : order.getItems()) {
                    if (item.getProductId() != null && item.getQuantity() != null && item.getQuantity() > 0) {
                        capacityService.releaseAnyCapacity(item.getProductId(), order.getEstimatedDeliveryDate(), item.getQuantity());
                    }
                }
            }
            order.setStatus(CommerceOrderStatus.CANCELLED);
            commerceOrderRepository.save(order);
            notificationService.notifyDailyBasketNotDelivered(order);
        }
        if (!unpaid.isEmpty()) {
            log.info("Cancelled {} unpaid daily basket orders for {}", unpaid.size(), today);
        }
        return orders.size();
    }

    /** A basket may be handed over only once it is paid and on its way (or confirmed). */
    static boolean isHandoverAllowed(CommerceOrder order) {
        if ("PENDING_PAYMENT".equalsIgnoreCase(order.getPaymentStatus())) {
            return false;
        }
        return order.getStatus() == CommerceOrderStatus.CONFIRMED
                || order.getStatus() == CommerceOrderStatus.OUT_FOR_DELIVERY;
    }
}
