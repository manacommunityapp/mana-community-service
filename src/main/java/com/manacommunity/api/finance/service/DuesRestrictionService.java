package com.manacommunity.api.finance.service;

import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.governance.entity.CommunityBylawConfig;
import com.manacommunity.api.governance.repository.CommunityBylawConfigRepository;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.resident.model.FlatMembership;
import com.manacommunity.api.resident.repository.FlatMembershipRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * Pauses a service for a flat with long-overdue maintenance, only where the society has set a limit.
 * An owner's household shares the owner's dues; a tenant answers only for invoices in their own name.
 */
@Service
@RequiredArgsConstructor
public class DuesRestrictionService {

    private static final Set<String> OPEN = Set.of("UNPAID", "OVERDUE", "PARTIAL");

    public enum Restricted {
        AMENITY_BOOKING("Amenity booking", CommunityBylawConfig::getAmenityBlockOverdueDays),
        HELPDESK("Raising non-urgent requests", CommunityBylawConfig::getHelpdeskBlockOverdueDays);

        private final String label;
        private final Function<CommunityBylawConfig, Integer> limit;

        Restricted(String label, Function<CommunityBylawConfig, Integer> limit) {
            this.label = label;
            this.limit = limit;
        }
    }

    private final CommunityBylawConfigRepository bylaws;
    private final InvoiceRepository invoices;
    private final FlatMembershipRepository memberships;

    @Transactional(readOnly = true)
    public void requireNotBlocked(Long communityId, Long userId, Restricted service) {
        if (communityId == null || userId == null) {
            return;
        }
        int days = bylaws.findByCommunityId(communityId).map(service.limit).orElse(0);
        if (days <= 0) {
            return;
        }
        LocalDate cutoff = LocalDate.now().minusDays(days);
        List<Invoice> overdue = payers(communityId, userId).stream()
                .flatMap(id -> invoices.findByResidentIdOrderByGeneratedAtDesc(id).stream())
                .filter(i -> i.getCommunity() != null && communityId.equals(i.getCommunity().getId()))
                .filter(i -> i.getStatus() != null && OPEN.contains(i.getStatus().toUpperCase()))
                .filter(i -> i.getDueDate() != null && i.getDueDate().isBefore(cutoff))
                .toList();
        if (overdue.isEmpty()) {
            return;
        }
        throw new UnauthorizedActionException(service.label + " is paused: " + overdue.size()
                + " maintenance invoice(s) are more than " + days
                + " days overdue.");
    }

    /** The accounts whose unpaid invoices count against this user. */
    private Set<Long> payers(Long communityId, Long userId) {
        Set<Long> payers = new LinkedHashSet<>();
        payers.add(userId);
        List<FlatMembership> all = memberships.findByCommunityIdWithFlatAndUser(communityId);
        Set<Long> householdFlats = all.stream()
                .filter(m -> current(m) && userId.equals(m.getUser().getId()) && !tenant(m))
                .map(m -> m.getFlat().getId())
                .collect(java.util.stream.Collectors.toSet());
        all.stream()
                .filter(m -> current(m) && householdFlats.contains(m.getFlat().getId()) && !tenant(m))
                .forEach(m -> payers.add(m.getUser().getId()));
        return payers;
    }

    private static boolean current(FlatMembership m) {
        return m.getFlat() != null && m.getUser() != null && !"REVOKED".equalsIgnoreCase(m.getAppAccessStatus());
    }

    private static boolean tenant(FlatMembership m) {
        return "TENANT".equalsIgnoreCase(m.getResidentType());
    }
}
