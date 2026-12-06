package com.manacommunity.api.finance.requisition;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.finance.dto.FinancePurchaseOrderDto;
import com.manacommunity.api.finance.service.FinancePurchaseOrderService;
import com.manacommunity.api.governance.repository.CommunityBylawConfigRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Requisitions and their approval. The bylaw amount that needs committee approval sets the steps: up to
 * it one approval, above it the treasurer too, above four times it an office bearer as well. Nobody
 * approves their own request or two levels of the same one.
 */
@Service
@RequiredArgsConstructor
public class PurchaseRequisitionService {

    private static final BigDecimal DEFAULT_LIMIT = new BigDecimal("50000");
    private static final List<List<String>> APPROVERS = List.of(
            List.of("ESTATE_MANAGER", "FACILITY_MANAGER", "COMMUNITY_ADMIN", "ADMIN"),
            List.of("TREASURER"),
            List.of("SECRETARY", "PRESIDENT"));

    private final PurchaseRequisitionRepository requisitions;
    private final CommunityBylawConfigRepository bylaws;
    private final FinancePurchaseOrderService purchaseOrders;

    public record ItemInput(String description, Integer quantity, String unit, BigDecimal estimatedRate) {
    }

    public record Input(String title, String department, String justification, List<ItemInput> items) {
    }

    public record OrderInput(Long vendorId, String vendorName) {
    }

    @Transactional(readOnly = true)
    public List<PurchaseRequisition> list(Long communityId) {
        List<PurchaseRequisition> all = requisitions.findByCommunityIdOrderByRequestedAtDesc(communityId);
        all.forEach(r -> {
            r.getItems().size();
            r.getDecisions().size();
        });
        return all;
    }

    @Transactional
    public PurchaseRequisition raise(Long communityId, AppUser requester, Input input) {
        if (input.title() == null || input.title().isBlank() || input.title().length() > 200) {
            throw new InvalidInputException("A title of up to 200 characters is required.");
        }
        if (input.items() == null || input.items().isEmpty() || input.items().size() > 100) {
            throw new InvalidInputException("List between 1 and 100 items.");
        }
        List<PurchaseRequisition.Item> items = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        for (ItemInput item : input.items()) {
            if (item.description() == null || item.description().isBlank() || item.description().length() > 300
                    || item.quantity() == null || item.quantity() < 1
                    || item.estimatedRate() == null || item.estimatedRate().signum() <= 0) {
                throw new InvalidInputException("Each item needs a description, a quantity and an estimated rate.");
            }
            items.add(new PurchaseRequisition.Item(item.description().trim(), item.quantity(), item.unit(),
                    item.estimatedRate()));
            total = total.add(item.estimatedRate().multiply(BigDecimal.valueOf(item.quantity())));
        }
        return requisitions.save(PurchaseRequisition.builder()
                .communityId(communityId)
                .title(input.title().trim())
                .department(trimmed(input.department(), 80))
                .justification(trimmed(input.justification(), 1000))
                .estimatedAmount(total)
                .status(PurchaseRequisition.Status.PENDING)
                .levelsRequired(levelsFor(communityId, total))
                .requestedBy(requester.getId())
                .requestedByName(requester.getFullName())
                .requestedAt(LocalDateTime.now())
                .items(items)
                .build());
    }

    @Transactional
    public PurchaseRequisition decide(Long communityId, Long id, AppUser approver, boolean approved, String comment) {
        PurchaseRequisition requisition = require(communityId, id);
        if (requisition.getStatus() != PurchaseRequisition.Status.PENDING) {
            throw new InvalidInputException("This requisition is already " + requisition.getStatus() + ".");
        }
        if (requisition.getRequestedBy().equals(approver.getId())) {
            throw new UnauthorizedActionException("You cannot approve your own requisition.");
        }
        if (requisition.getDecisions().stream().anyMatch(d -> d.getApproverId().equals(approver.getId()))) {
            throw new UnauthorizedActionException("You have already approved a level of this requisition.");
        }
        List<String> wanted = APPROVERS.get(requisition.getDecisions().size());
        if (wanted.stream().noneMatch(approver::hasRole)) {
            throw new UnauthorizedActionException("This level is approved by: "
                    + String.join(" or ", wanted).replace('_', ' ').toLowerCase() + ".");
        }
        if (!approved && (comment == null || comment.isBlank())) {
            throw new InvalidInputException("Say why it is rejected.");
        }
        requisition.getDecisions().add(new PurchaseRequisition.Decision(approver.getId(), approver.getFullName(),
                approved, trimmed(comment, 500), LocalDateTime.now()));
        if (!approved) {
            requisition.setStatus(PurchaseRequisition.Status.REJECTED);
        } else if (requisition.getDecisions().size() >= requisition.getLevelsRequired()) {
            requisition.setStatus(PurchaseRequisition.Status.APPROVED);
        }
        requisition.getItems().size();
        return requisitions.save(requisition);
    }

    /** Raises the purchase order for an approved requisition, once. */
    @Transactional
    public PurchaseRequisition order(Long communityId, Long id, OrderInput input) {
        PurchaseRequisition requisition = require(communityId, id);
        if (requisition.getStatus() != PurchaseRequisition.Status.APPROVED) {
            throw new InvalidInputException("Only an approved requisition can be ordered.");
        }
        if (input.vendorName() == null || input.vendorName().isBlank()) {
            throw new InvalidInputException("Name the vendor.");
        }
        FinancePurchaseOrderDto order = purchaseOrders.create(FinancePurchaseOrderDto.builder()
                .status("APPROVED")
                .vendorId(input.vendorId())
                .vendorName(input.vendorName().trim())
                .notes("From requisition #" + requisition.getId() + ": " + requisition.getTitle())
                .currency("INR")
                .subtotal(requisition.getEstimatedAmount())
                .discount(BigDecimal.ZERO)
                .tax(BigDecimal.ZERO)
                .otherCharges(BigDecimal.ZERO)
                .grandTotal(requisition.getEstimatedAmount())
                .items(requisition.getItems().stream().map(i -> FinancePurchaseOrderDto.Line.builder()
                        .item(i.getDescription().length() > 100 ? i.getDescription().substring(0, 100) : i.getDescription())
                        .description(i.getDescription())
                        .qty(i.getQuantity())
                        .cost(i.getEstimatedRate())
                        .lineTotal(i.getEstimatedRate().multiply(BigDecimal.valueOf(i.getQuantity())))
                        .build()).toList())
                .build(), communityId);
        requisition.setPurchaseOrderId(order.getId());
        requisition.setStatus(PurchaseRequisition.Status.ORDERED);
        requisition.getDecisions().size();
        return requisitions.save(requisition);
    }

    int levelsFor(Long communityId, BigDecimal amount) {
        BigDecimal limit = bylaws.findByCommunityId(communityId)
                .map(c -> c.getCommitteeApprovalRequiredAbove())
                .filter(v -> v != null && v.signum() > 0)
                .orElse(DEFAULT_LIMIT);
        if (amount.compareTo(limit) <= 0) {
            return 1;
        }
        return amount.compareTo(limit.multiply(BigDecimal.valueOf(4))) <= 0 ? 2 : 3;
    }

    private PurchaseRequisition require(Long communityId, Long id) {
        return requisitions.findByIdAndCommunityId(id, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("Requisition", id));
    }

    private static String trimmed(String value, int most) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String text = value.trim();
        return text.length() > most ? text.substring(0, most) : text;
    }
}
