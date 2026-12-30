package com.manacommunity.api.fresh.security;

import com.manacommunity.api.fresh.fulfilment.model.FreshFulfilmentItem;
import com.manacommunity.api.fresh.fulfilment.repository.FreshFulfilmentGroupRepository;
import com.manacommunity.api.fresh.fulfilment.repository.FreshFulfilmentItemRepository;
import com.manacommunity.api.fresh.vendor.repository.FreshVendorStaffRepository;
import com.manacommunity.api.config.tenant.TenantContext;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.vendor.commerce.model.VendorProduct;
import com.manacommunity.api.vendor.commerce.repository.VendorProductRepository;
import com.manacommunity.api.vendor.repository.VmsVendorRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

/**
 * Whose vendor is this? Holding the VENDOR role is not enough to change a vendor's records: it must be the vendor
 * the person works for, or one of the society they manage.
 */
@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class VendorAccess {

    private static final Set<String> OFFICE = Set.of(
            "ROLE_ADMIN", "ROLE_COMMUNITY_ADMIN", "ROLE_FOOD_OS_ADMIN", "ROLE_VENDOR_MANAGEMENT_ADMIN");

    private final FreshVendorStaffRepository staffRepository;
    private final VmsVendorRepository vendorRepository;
    private final VendorProductRepository productRepository;
    private final FreshFulfilmentItemRepository fulfilmentItemRepository;
    private final FreshFulfilmentGroupRepository fulfilmentGroupRepository;

    /** For a record that names only its vendor. */
    public void requireVendor(UserPrincipal user, Long vendorId) {
        allow(isStaff(user, vendorId) || isOfficeOf(user, societyOfVendor(user, vendorId)));
    }

    /** For a record that also names the society it is for. */
    public void requireVendor(UserPrincipal user, Long vendorId, Long communityId) {
        allow(isStaff(user, vendorId) || isOfficeOf(user, communityId));
    }

    /** As above, and for the society's own staff, who hand the orders over. */
    public void requireVendorOrSocietyStaff(UserPrincipal user, Long vendorId, Long communityId) {
        allow(isStaff(user, vendorId) || isOfficeOf(user, communityId)
                || (has(user, Set.of("ROLE_STAFF")) && inSociety(user, communityId)));
    }

    public void requireOffice(UserPrincipal user, Long communityId) {
        allow(isOfficeOf(user, communityId));
    }

    public void requireProduct(UserPrincipal user, Long productId) {
        VendorProduct product = productId == null ? null : productRepository.findById(productId).orElse(null);
        if (product == null) {
            throw new IllegalArgumentException("Product not found: " + productId);
        }
        allow((product.getVendorUser() != null && user != null && product.getVendorUser().getId().equals(user.getId()))
                || (product.getVendor() != null && isStaff(user, product.getVendor().getId()))
                || isOfficeOf(user, product.getCommunity() != null ? product.getCommunity().getId() : null));
    }

    /** For an item of an order. Without an item, the person's vendor must have a part in the order. */
    public void requireOrderItem(UserPrincipal user, Long orderId, Long fulfilmentItemId) {
        if (fulfilmentItemId == null) {
            allow(fulfilmentGroupRepository.findByOrderId(orderId).stream().anyMatch(group ->
                    (group.getVendor() != null && isStaff(user, group.getVendor().getId()))
                            || isOfficeOf(user, group.getOrder().getCommunity().getId())));
            return;
        }
        FreshFulfilmentItem item = fulfilmentItemRepository.findById(fulfilmentItemId).orElse(null);
        var group = item == null ? null : item.getFulfilmentGroup();
        if (group == null || group.getOrder() == null || !group.getOrder().getId().equals(orderId)) {
            throw new IllegalArgumentException("This item is not part of the order.");
        }
        allow((group.getVendor() != null && isStaff(user, group.getVendor().getId()))
                || isOfficeOf(user, group.getOrder().getCommunity() != null ? group.getOrder().getCommunity().getId() : null));
    }

    private boolean isStaff(UserPrincipal user, Long vendorId) {
        return user != null && user.getId() != null && vendorId != null
                && staffRepository.existsByVendorIdAndUserIdAndIsActiveTrue(vendorId, user.getId());
    }

    private Long societyOfVendor(UserPrincipal user, Long vendorId) {
        if (vendorId == null || !has(user, OFFICE)) {
            return null;
        }
        return vendorRepository.findById(vendorId)
                .map(vendor -> vendor.getCommunity() != null ? vendor.getCommunity().getId() : null).orElse(null);
    }

    private static boolean isOfficeOf(UserPrincipal user, Long communityId) {
        return has(user, Set.of("ROLE_SUPER_ADMIN")) || (has(user, OFFICE) && inSociety(user, communityId));
    }

    private static boolean inSociety(UserPrincipal user, Long communityId) {
        return communityId != null
                && (communityId.equals(user.getCommunityId()) || communityId.equals(TenantContext.getCommunityId()));
    }

    private static boolean has(UserPrincipal user, Set<String> roles) {
        return user != null && user.getAuthorities() != null
                && user.getAuthorities().stream().anyMatch(a -> roles.contains(a.getAuthority()));
    }

    private static void allow(boolean allowed) {
        if (!allowed) {
            throw new AccessDeniedException("This belongs to another vendor or society.");
        }
    }
}
