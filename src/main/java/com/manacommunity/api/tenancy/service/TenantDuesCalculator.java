package com.manacommunity.api.tenancy.service;

import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.repository.BillingRunLineItemRepository;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.tenancy.entity.TenantRecord;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** What is still owed before a tenant's flat can be cleared: the flat's bills and the tenant's own. */
@Component
@RequiredArgsConstructor
public class TenantDuesCalculator {

    private final InvoiceRepository invoiceRepository;
    private final BillingRunLineItemRepository lineItemRepository;
    private final AppUserRepository userRepository;

    public BigDecimal outstanding(TenantRecord tenant) {
        Map<Long, Invoice> unpaid = new LinkedHashMap<>();
        Set<String> labels = flatLabels(tenant.getTowerName(), tenant.getFlatNumber());
        if (!labels.isEmpty()) {
            lineItemRepository.findUnpaidInvoicesForFlats(tenant.getCommunityId(), labels)
                    .forEach(invoice -> unpaid.put(invoice.getId(), invoice));
        }
        account(tenant).ifPresent(user -> invoiceRepository
                .findUnpaidByResident(tenant.getCommunityId(), user.getId())
                .forEach(invoice -> unpaid.put(invoice.getId(), invoice)));
        return unpaid.values().stream()
                .map(invoice -> invoice.getTotalAmount() != null ? invoice.getTotalAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private Optional<AppUser> account(TenantRecord tenant) {
        Optional<AppUser> byPhone = tenant.getTenantPhone() == null ? Optional.empty()
                : userRepository.findByPhone(tenant.getTenantPhone());
        if (byPhone.isPresent() || tenant.getTenantEmail() == null) {
            return byPhone;
        }
        return userRepository.findByEmailIgnoreCase(tenant.getTenantEmail());
    }

    /**
     * The ways billing may have labelled this flat. A bare number is used only when there is no tower,
     * so that "302" in one tower never picks up "302" in another.
     */
    static Set<String> flatLabels(String towerName, String flatNumber) {
        Set<String> labels = new LinkedHashSet<>();
        if (flatNumber == null || flatNumber.isBlank()) {
            return labels;
        }
        String flat = flatNumber.trim().toUpperCase();
        String tower = towerName == null ? "" : towerName.trim().toUpperCase();
        if (flat.contains("-") || tower.isEmpty()) {
            labels.add(flat);
        }
        if (!tower.isEmpty() && !flat.contains("-")) {
            labels.add(tower + "-" + flat);
            labels.add(tower.substring(tower.lastIndexOf(' ') + 1) + "-" + flat);
        }
        return labels;
    }
}
