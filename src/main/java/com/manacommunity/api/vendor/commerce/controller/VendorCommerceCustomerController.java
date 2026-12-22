package com.manacommunity.api.vendor.commerce.controller;

import com.manacommunity.api.constants.PermissionConstants;
import com.manacommunity.api.marketplace.repository.MarketOrderRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

@RestController
@RequestMapping("/api/vendor/commerce/customers")
@RequiredArgsConstructor
public class VendorCommerceCustomerController {

    private final MarketOrderRepository orderRepository;
    private final LoggedInUserService loggedInUserService;

    public record VendorCustomerSummary(Long buyerId, String buyerName, Long orderCount,
                                        LocalDateTime latestOrderAt) {}

    @GetMapping
    @PreAuthorize("hasAuthority('" + PermissionConstants.VIEW_COMMERCE_ORDERS + "')")
    public Page<VendorCustomerSummary> getCustomers(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        if (user.getCommunity() == null || user.getCommunity().getId() == null) {
            throw new AccessDeniedException("Select an authorised community before viewing customers");
        }
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        return orderRepository.findSellerCustomers(user.getId(), user.getCommunity().getId(), pageable)
                .map(item -> new VendorCustomerSummary(item.getBuyerId(), item.getBuyerName(),
                        item.getOrderCount(), item.getLatestOrderAt()));
    }
}
