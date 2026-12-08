package com.manacommunity.api.vendor.service;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.vendor.dto.VmsProcurementDtos.*;
import com.manacommunity.api.vendor.entity.*;
import com.manacommunity.api.vendor.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Community VMS purchase-to-pay workflow (Requests -> Quotations -> PO -> GRN -> 3-Way Match).
 */
@Service
@RequiredArgsConstructor
public class VmsProcurementService {

    private static final BigDecimal PRICE_TOLERANCE_RATIO = new BigDecimal("0.02");

    private final VmsPurchaseRequestRepository requestRepo;
    private final VmsQuotationRepository quotationRepo;
    private final VmsPurchaseOrderRepository poRepo;
    private final VmsPurchaseOrderItemRepository poItemRepo;
    private final VmsGoodsReceiptRepository grnRepo;
    private final VmsGoodsReceiptItemRepository grnItemRepo;
    private final VmsInvoiceRepository invoiceRepo;
    private final VmsInvoiceItemRepository invoiceItemRepo;
    private final VmsVendorRepository vendorRepo;

    @Transactional(readOnly = true)
    public List<PurchaseRequestDto> getRequests(Long communityId) {
        return requestRepo.findByCommunityId(communityId,
                        PageRequest.of(0, 100, Sort.by(Sort.Direction.DESC, "createdAt")))
                .stream()
                .map(this::toRequestDto)
                .toList();
    }

    @Transactional
    public PurchaseRequestDto createRequest(AppUser caller, CreatePurchaseRequestCommand cmd) {
        Community community = requireCommunity(caller);
        if (cmd == null || cmd.title() == null || cmd.title().isBlank()) {
            throw new InvalidInputException("Request title is required.");
        }
        VmsPurchaseRequest entity = VmsPurchaseRequest.builder()
                .requestNumber("PR-" + System.currentTimeMillis())
                .title(cmd.title().trim())
                .description(cmd.description())
                .category(cmd.category() != null ? cmd.category().trim() : "GENERAL")
                .priority(cmd.priority() != null && !cmd.priority().isBlank() ? cmd.priority().trim() : "MEDIUM")
                .status(VmsPurchaseRequest.PurchaseRequestStatus.SUBMITTED)
                .department(cmd.category())
                .totalEstimatedCost(cmd.estimatedAmount() != null ? cmd.estimatedAmount() : BigDecimal.ZERO)
                .community(community)
                .build();
        entity.setCreatedBy(caller.getId());
        VmsPurchaseRequest saved = requestRepo.save(entity);
        return toRequestDto(saved, caller.getFullName());
    }

    @Transactional
    public PurchaseRequestDto approveRequest(AppUser caller, Long id, String approvalNotes) {
        Community community = requireCommunity(caller);
        VmsPurchaseRequest req = requestRepo.findByIdAndCommunityId(id, community.getId())
                .orElseThrow(() -> new ResourceNotFoundException("PurchaseRequest", id));
        req.setStatus(VmsPurchaseRequest.PurchaseRequestStatus.APPROVED);
        req.setApprovedByUser(caller);
        req.setApprovedAt(LocalDateTime.now());
        if (approvalNotes != null && !approvalNotes.isBlank()) {
            req.setApprovalNotes(approvalNotes.trim());
        }
        return toRequestDto(requestRepo.save(req));
    }

    @Transactional(readOnly = true)
    public List<QuotationDto> getQuotations(Long communityId, Long requestId) {
        if (requestId != null) {
            VmsPurchaseRequest pr = requestRepo.findByIdAndCommunityId(requestId, communityId)
                    .orElseThrow(() -> new ResourceNotFoundException("PurchaseRequest", requestId));
            return quotationRepo.findByPurchaseRequestId(pr.getId()).stream()
                    .map(this::toQuotationDto)
                    .toList();
        }
        return quotationRepo.findByCommunityId(communityId,
                        PageRequest.of(0, 100, Sort.by(Sort.Direction.DESC, "createdAt")))
                .stream()
                .map(this::toQuotationDto)
                .toList();
    }

    @Transactional
    public QuotationDto createQuotation(AppUser caller, CreateQuotationCommand cmd) {
        Community community = requireCommunity(caller);
        if (cmd == null || cmd.vendorId() == null) {
            throw new InvalidInputException("vendorId is required.");
        }
        VmsVendor vendor = vendorRepo.findByIdAndCommunityId(cmd.vendorId(), community.getId())
                .orElseThrow(() -> new ResourceNotFoundException("VmsVendor", cmd.vendorId()));

        VmsPurchaseRequest pr = null;
        if (cmd.purchaseRequestId() != null) {
            pr = requestRepo.findByIdAndCommunityId(cmd.purchaseRequestId(), community.getId())
                    .orElseThrow(() -> new ResourceNotFoundException("PurchaseRequest", cmd.purchaseRequestId()));
        }

        BigDecimal total = cmd.totalAmount() != null ? cmd.totalAmount() : BigDecimal.ZERO;
        VmsQuotation q = VmsQuotation.builder()
                .quotationNumber("QT-" + System.currentTimeMillis())
                .purchaseRequest(pr)
                .vendor(vendor)
                .community(community)
                .status(VmsQuotation.QuotationStatus.SUBMITTED)
                .totalAmount(total)
                .grandTotal(total)
                .deliveryDays(cmd.deliveryTimelineDays() != null ? cmd.deliveryTimelineDays() : 7)
                .paymentTerms(cmd.paymentTerms())
                .notes(cmd.notes())
                .submittedAt(LocalDateTime.now())
                .build();
        return toQuotationDto(quotationRepo.save(q));
    }

    @Transactional(readOnly = true)
    public List<PurchaseOrderDto> getOrders(Long communityId) {
        return poRepo.findByCommunityId(communityId,
                        PageRequest.of(0, 100, Sort.by(Sort.Direction.DESC, "createdAt")))
                .stream()
                .map(po -> toOrderDto(po, poItemRepo.findByPurchaseOrderIdOrderBySortOrder(po.getId())))
                .toList();
    }

    @Transactional
    public PurchaseOrderDto createOrder(AppUser caller, CreatePurchaseOrderCommand cmd) {
        Community community = requireCommunity(caller);
        if (cmd == null || cmd.vendorId() == null) {
            throw new InvalidInputException("vendorId is required.");
        }
        VmsVendor vendor = vendorRepo.findByIdAndCommunityId(cmd.vendorId(), community.getId())
                .orElseThrow(() -> new ResourceNotFoundException("VmsVendor", cmd.vendorId()));

        VmsQuotation quotation = null;
        if (cmd.quotationId() != null) {
            quotation = quotationRepo.findByIdAndCommunityId(cmd.quotationId(), community.getId())
                    .orElseThrow(() -> new ResourceNotFoundException("Quotation", cmd.quotationId()));
        }

        List<PurchaseOrderItemDto> incomingItems = cmd.items() != null ? cmd.items() : List.of();
        BigDecimal computedSubtotal = BigDecimal.ZERO;
        BigDecimal computedTax = BigDecimal.ZERO;
        for (PurchaseOrderItemDto item : incomingItems) {
            BigDecimal qty = item.quantity() != null ? item.quantity() : BigDecimal.ONE;
            BigDecimal unitPrice = item.unitPrice() != null ? item.unitPrice() : BigDecimal.ZERO;
            BigDecimal lineBase = qty.multiply(unitPrice);
            BigDecimal taxPct = item.taxPercent() != null ? item.taxPercent() : BigDecimal.ZERO;
            BigDecimal lineTax = lineBase.multiply(taxPct).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
            computedSubtotal = computedSubtotal.add(lineBase);
            computedTax = computedTax.add(lineTax);
        }

        BigDecimal subtotal = cmd.subtotal() != null ? cmd.subtotal() : computedSubtotal;
        BigDecimal tax = cmd.taxAmount() != null ? cmd.taxAmount() : computedTax;
        BigDecimal grandTotal = cmd.totalAmount() != null ? cmd.totalAmount() : subtotal.add(tax);

        LocalDate deliveryDue = (cmd.deliveryDueDate() != null && !cmd.deliveryDueDate().isBlank())
                ? LocalDate.parse(cmd.deliveryDueDate().trim())
                : LocalDate.now().plusDays(14);

        VmsPurchaseOrder po = VmsPurchaseOrder.builder()
                .poNumber("PO-" + System.currentTimeMillis())
                .vendor(vendor)
                .quotation(quotation)
                .community(community)
                .status(VmsPurchaseOrder.PurchaseOrderStatus.APPROVED)
                .totalAmount(subtotal)
                .taxAmount(tax)
                .grandTotal(grandTotal)
                .deliveryDate(deliveryDue)
                .deliveryAddress(cmd.shippingAddress())
                .termsConditions(cmd.notes())
                .approvedByUser(caller)
                .approvedAt(LocalDateTime.now())
                .build();
        po.setCreatedBy(caller.getId());
        VmsPurchaseOrder savedPo = poRepo.save(po);

        List<VmsPurchaseOrderItem> savedItems = new ArrayList<>();
        int idx = 0;
        for (PurchaseOrderItemDto item : incomingItems) {
            BigDecimal qty = item.quantity() != null ? item.quantity() : BigDecimal.ONE;
            BigDecimal unitPrice = item.unitPrice() != null ? item.unitPrice() : BigDecimal.ZERO;
            BigDecimal taxPct = item.taxPercent() != null ? item.taxPercent() : BigDecimal.ZERO;
            BigDecimal total = item.totalAmount() != null ? item.totalAmount()
                    : qty.multiply(unitPrice).multiply(BigDecimal.ONE.add(taxPct.divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP)));
            VmsPurchaseOrderItem entity = VmsPurchaseOrderItem.builder()
                    .purchaseOrder(savedPo)
                    .itemName(item.itemName() != null ? item.itemName().trim() : "Item")
                    .specification(item.description())
                    .quantity(qty)
                    .unit(item.unitOfMeasure())
                    .unitPrice(unitPrice)
                    .taxPercent(taxPct)
                    .total(total.setScale(2, RoundingMode.HALF_UP))
                    .receivedQuantity(BigDecimal.ZERO)
                    .sortOrder(idx++)
                    .build();
            savedItems.add(poItemRepo.save(entity));
        }

        return toOrderDto(savedPo, savedItems);
    }

    @Transactional
    public PurchaseOrderDto updateOrderStatus(Long communityId, Long id, String statusRaw) {
        VmsPurchaseOrder po = poRepo.findByIdAndCommunityId(id, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("PurchaseOrder", id));
        if (statusRaw == null || statusRaw.isBlank()) {
            throw new InvalidInputException("status is required.");
        }
        try {
            po.setStatus(VmsPurchaseOrder.PurchaseOrderStatus.valueOf(statusRaw.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException e) {
            throw new InvalidInputException("Unsupported purchase order status: " + statusRaw);
        }
        VmsPurchaseOrder saved = poRepo.save(po);
        return toOrderDto(saved, poItemRepo.findByPurchaseOrderIdOrderBySortOrder(saved.getId()));
    }

    @Transactional(readOnly = true)
    public List<GoodsReceiptDto> getGoodsReceipts(Long communityId, Long orderId) {
        List<VmsGoodsReceipt> grns = orderId != null
                ? grnRepo.findByCommunityIdAndPurchaseOrderIdOrderByCreatedAtDesc(communityId, orderId)
                : grnRepo.findByCommunityId(communityId,
                        PageRequest.of(0, 100, Sort.by(Sort.Direction.DESC, "createdAt"))).getContent();
        return grns.stream()
                .map(grn -> toGrnDto(grn, grnItemRepo.findByGoodsReceiptIdOrderBySortOrder(grn.getId())))
                .toList();
    }

    @Transactional
    public GoodsReceiptDto createGoodsReceipt(AppUser caller, CreateGoodsReceiptCommand cmd) {
        Community community = requireCommunity(caller);
        if (cmd == null || cmd.purchaseOrderId() == null) {
            throw new InvalidInputException("purchaseOrderId is required.");
        }
        VmsPurchaseOrder po = poRepo.findByIdAndCommunityId(cmd.purchaseOrderId(), community.getId())
                .orElseThrow(() -> new ResourceNotFoundException("PurchaseOrder", cmd.purchaseOrderId()));

        VmsGoodsReceipt grn = VmsGoodsReceipt.builder()
                .grnNumber("GRN-" + System.currentTimeMillis())
                .purchaseOrder(po)
                .vendor(po.getVendor())
                .community(community)
                .status("INSPECTED")
                .receivedDate(LocalDate.now())
                .receivedByUser(caller)
                .vehicleNumber(cmd.vehicleNumber())
                .challanNumber(cmd.challanNumber())
                .invoiceNumber(cmd.invoiceNumber())
                .notes(cmd.remarks())
                .build();
        grn.setCreatedBy(caller.getId());
        VmsGoodsReceipt savedGrn = grnRepo.save(grn);

        List<VmsPurchaseOrderItem> poItems = poItemRepo.findByPurchaseOrderIdOrderBySortOrder(po.getId());
        Map<Long, VmsPurchaseOrderItem> poItemById = new HashMap<>();
        for (VmsPurchaseOrderItem pItem : poItems) {
            poItemById.put(pItem.getId(), pItem);
        }

        List<VmsGoodsReceiptItem> savedItems = new ArrayList<>();
        int idx = 0;
        if (cmd.items() != null) {
            for (GoodsReceiptItemDto dto : cmd.items()) {
                VmsPurchaseOrderItem linkedPoItem = dto.poItemId() != null ? poItemById.get(dto.poItemId()) : null;
                BigDecimal ordered = dto.orderedQuantity() != null ? dto.orderedQuantity()
                        : (linkedPoItem != null ? linkedPoItem.getQuantity() : BigDecimal.ZERO);
                BigDecimal received = dto.receivedQuantity() != null ? dto.receivedQuantity() : BigDecimal.ZERO;
                BigDecimal accepted = dto.acceptedQuantity() != null ? dto.acceptedQuantity() : received;
                BigDecimal rejected = dto.rejectedQuantity() != null ? dto.rejectedQuantity()
                        : received.subtract(accepted).max(BigDecimal.ZERO);

                LocalDate expiry = null;
                if (dto.expiryDate() != null && !dto.expiryDate().isBlank()) {
                    expiry = LocalDate.parse(dto.expiryDate().trim());
                }

                VmsGoodsReceiptItem item = VmsGoodsReceiptItem.builder()
                        .goodsReceipt(savedGrn)
                        .poItem(linkedPoItem)
                        .itemName(dto.itemName() != null ? dto.itemName().trim()
                                : (linkedPoItem != null ? linkedPoItem.getItemName() : "Item"))
                        .orderedQuantity(ordered)
                        .receivedQuantity(received)
                        .acceptedQuantity(accepted)
                        .rejectedQuantity(rejected)
                        .rejectionReason(dto.rejectionReason())
                        .unitPrice(dto.unitPrice() != null ? dto.unitPrice()
                                : (linkedPoItem != null ? linkedPoItem.getUnitPrice() : BigDecimal.ZERO))
                        .batchNumber(dto.batchNumber())
                        .expiryDate(expiry)
                        .sortOrder(idx++)
                        .build();
                savedItems.add(grnItemRepo.save(item));

                if (linkedPoItem != null) {
                    BigDecimal prev = linkedPoItem.getReceivedQuantity() != null
                            ? linkedPoItem.getReceivedQuantity() : BigDecimal.ZERO;
                    linkedPoItem.setReceivedQuantity(prev.add(accepted));
                    poItemRepo.save(linkedPoItem);
                }
            }
        }

        boolean allReceived = !poItems.isEmpty() && poItems.stream().allMatch(item -> {
            BigDecimal rec = item.getReceivedQuantity() != null ? item.getReceivedQuantity() : BigDecimal.ZERO;
            return rec.compareTo(item.getQuantity()) >= 0;
        });
        po.setStatus(allReceived
                ? VmsPurchaseOrder.PurchaseOrderStatus.RECEIVED
                : VmsPurchaseOrder.PurchaseOrderStatus.PARTIALLY_RECEIVED);
        poRepo.save(po);

        return toGrnDto(savedGrn, savedItems);
    }

    @Transactional
    public ThreeWayMatchResultDto performThreeWayMatch(Long communityId, Long invoiceId) {
        VmsInvoice invoice = invoiceRepo.findByIdAndCommunityId(invoiceId, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice", invoiceId));
        VmsPurchaseOrder po = invoice.getPurchaseOrder();
        if (po == null) {
            throw new InvalidInputException("Invoice " + invoice.getInvoiceNumber() + " is not linked to a Purchase Order.");
        }

        List<VmsPurchaseOrderItem> poItems = poItemRepo.findByPurchaseOrderIdOrderBySortOrder(po.getId());
        List<VmsGoodsReceipt> grns = grnRepo.findByCommunityIdAndPurchaseOrderIdOrderByCreatedAtDesc(communityId, po.getId());
        List<VmsGoodsReceiptItem> grnItems = grns.stream()
                .flatMap(grn -> grnItemRepo.findByGoodsReceiptIdOrderBySortOrder(grn.getId()).stream())
                .toList();
        List<VmsInvoiceItem> invItems = invoiceItemRepo.findByInvoiceIdOrderBySortOrder(invoice.getId());

        List<ThreeWayMatchLineResultDto> lineMatches = new ArrayList<>();
        boolean quantityDiscrepancy = false;
        boolean priceDiscrepancy = false;
        BigDecimal totalGrnAmount = BigDecimal.ZERO;

        for (int i = 0; i < poItems.size(); i++) {
            VmsPurchaseOrderItem poItem = poItems.get(i);
            BigDecimal acceptedQty = grnItems.stream()
                    .filter(gi -> (gi.getPoItem() != null && gi.getPoItem().getId().equals(poItem.getId()))
                            || poItem.getItemName().equalsIgnoreCase(gi.getItemName()))
                    .map(VmsGoodsReceiptItem::getAcceptedQuantity)
                    .filter(Objects::nonNull)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            VmsInvoiceItem invItem = findMatchingInvoiceItem(poItem, i, invItems);
            BigDecimal invQty = invItem != null && invItem.getQuantity() != null
                    ? invItem.getQuantity() : poItem.getQuantity();
            BigDecimal invPrice = invItem != null && invItem.getUnitPrice() != null
                    ? invItem.getUnitPrice() : poItem.getUnitPrice();

            totalGrnAmount = totalGrnAmount.add(acceptedQty.multiply(poItem.getUnitPrice()));

            String lineStatus;
            String remarks;
            BigDecimal priceDiff = invPrice.subtract(poItem.getUnitPrice()).abs();
            BigDecimal maxAllowedDiff = poItem.getUnitPrice().multiply(PRICE_TOLERANCE_RATIO);

            if (grns.isEmpty() || acceptedQty.compareTo(BigDecimal.ZERO) <= 0) {
                lineStatus = "UNRECEIVED_ITEM";
                remarks = "No accepted GRN quantity recorded for this item.";
                quantityDiscrepancy = true;
            } else if (invQty.compareTo(acceptedQty) > 0 || acceptedQty.compareTo(poItem.getQuantity()) < 0) {
                lineStatus = "QUANTITY_MISMATCH";
                remarks = String.format("PO=%s, GRN=%s, Invoice=%s", poItem.getQuantity(), acceptedQty, invQty);
                quantityDiscrepancy = true;
            } else if (priceDiff.compareTo(maxAllowedDiff) > 0) {
                lineStatus = "PRICE_MISMATCH";
                remarks = String.format("PO unit=%s, Invoice unit=%s", poItem.getUnitPrice(), invPrice);
                priceDiscrepancy = true;
            } else {
                lineStatus = "MATCHED";
                remarks = "PO, GRN and Invoice quantities and unit price match.";
            }

            lineMatches.add(new ThreeWayMatchLineResultDto(
                    poItem.getId(),
                    poItem.getItemName(),
                    poItem.getQuantity(),
                    acceptedQty,
                    invQty,
                    poItem.getUnitPrice(),
                    invPrice,
                    lineStatus,
                    remarks
            ));
        }

        if (poItems.isEmpty() && grns.isEmpty()) {
            quantityDiscrepancy = true;
        }

        boolean matched = !quantityDiscrepancy && !priceDiscrepancy && !grns.isEmpty();
        BigDecimal totalPoAmount = po.getGrandTotal() != null ? po.getGrandTotal() : po.getTotalAmount();
        BigDecimal totalInvoiceAmount = invoice.getTotalAmount() != null ? invoice.getTotalAmount() : BigDecimal.ZERO;

        if (!matched) {
            invoice.setStatus(VmsInvoice.InvoiceStatus.DISPUTED);
            invoiceRepo.save(invoice);
        }

        String summaryNote = matched
                ? "Three-way match passed across PO, GRN and Invoice."
                : "Discrepancies found between PO, GRN and Invoice.";

        return new ThreeWayMatchResultDto(
                invoice.getId(),
                invoice.getInvoiceNumber(),
                po.getId(),
                po.getPoNumber(),
                matched,
                totalPoAmount,
                totalGrnAmount.setScale(2, RoundingMode.HALF_UP),
                totalInvoiceAmount,
                quantityDiscrepancy,
                priceDiscrepancy,
                summaryNote,
                lineMatches
        );
    }

    private VmsInvoiceItem findMatchingInvoiceItem(
            VmsPurchaseOrderItem poItem, int index, List<VmsInvoiceItem> invItems) {
        for (VmsInvoiceItem item : invItems) {
            if (item.getDescription() != null
                    && item.getDescription().toLowerCase(Locale.ROOT).contains(poItem.getItemName().toLowerCase(Locale.ROOT))) {
                return item;
            }
        }
        return index < invItems.size() ? invItems.get(index) : null;
    }

    private Community requireCommunity(AppUser caller) {
        if (caller.getCommunity() == null) {
            throw new InvalidInputException("Caller must belong to a community.");
        }
        return caller.getCommunity();
    }

    private PurchaseRequestDto toRequestDto(VmsPurchaseRequest r) {
        String requestedBy = r.getCreatedByUser() != null ? r.getCreatedByUser().getFullName() : "Admin";
        return toRequestDto(r, requestedBy);
    }

    private PurchaseRequestDto toRequestDto(VmsPurchaseRequest r, String requestedByFallback) {
        return new PurchaseRequestDto(
                r.getId(),
                r.getRequestNumber(),
                r.getTitle(),
                r.getDescription(),
                r.getCategory() != null ? r.getCategory() : r.getDepartment(),
                r.getTotalEstimatedCost(),
                r.getPriority(),
                r.getStatus().name(),
                r.getCreatedByUser() != null ? r.getCreatedByUser().getFullName() : requestedByFallback,
                r.getApprovedByUser() != null ? r.getApprovedByUser().getFullName() : null,
                r.getApprovalNotes(),
                r.getCreatedAt() != null ? r.getCreatedAt().toString() : LocalDateTime.now().toString()
        );
    }

    private QuotationDto toQuotationDto(VmsQuotation q) {
        return new QuotationDto(
                q.getId(),
                q.getPurchaseRequest() != null ? q.getPurchaseRequest().getId() : null,
                q.getQuotationNumber(),
                q.getVendor().getId(),
                q.getVendor().getBusinessName(),
                q.getGrandTotal(),
                q.getDeliveryDays() != null ? q.getDeliveryDays() : 0,
                q.getPaymentTerms(),
                null,
                q.getStatus().name(),
                q.getNotes(),
                q.getCreatedAt() != null ? q.getCreatedAt().toString() : LocalDateTime.now().toString()
        );
    }

    private PurchaseOrderDto toOrderDto(VmsPurchaseOrder po, List<VmsPurchaseOrderItem> items) {
        List<PurchaseOrderItemDto> itemDtos = items.stream()
                .map(i -> new PurchaseOrderItemDto(
                        i.getId(),
                        i.getItemName(),
                        i.getSpecification(),
                        null,
                        i.getQuantity(),
                        i.getUnit(),
                        i.getUnitPrice(),
                        i.getTaxPercent(),
                        i.getTotal(),
                        i.getReceivedQuantity()
                ))
                .toList();
        return new PurchaseOrderDto(
                po.getId(),
                po.getPoNumber(),
                po.getVendor().getId(),
                po.getVendor().getBusinessName(),
                po.getQuotation() != null ? po.getQuotation().getId() : null,
                po.getCreatedAt() != null ? po.getCreatedAt().toLocalDate().toString() : LocalDate.now().toString(),
                po.getDeliveryDate() != null ? po.getDeliveryDate().toString() : null,
                null,
                po.getDeliveryAddress(),
                po.getTotalAmount(),
                po.getTaxAmount(),
                po.getGrandTotal(),
                po.getStatus().name(),
                po.getTermsConditions(),
                itemDtos,
                po.getCreatedAt() != null ? po.getCreatedAt().toString() : LocalDateTime.now().toString()
        );
    }

    private GoodsReceiptDto toGrnDto(VmsGoodsReceipt g, List<VmsGoodsReceiptItem> items) {
        List<GoodsReceiptItemDto> itemDtos = items.stream()
                .map(i -> new GoodsReceiptItemDto(
                        i.getId(),
                        i.getPoItem() != null ? i.getPoItem().getId() : null,
                        i.getItemName(),
                        i.getOrderedQuantity(),
                        i.getReceivedQuantity(),
                        i.getAcceptedQuantity(),
                        i.getRejectedQuantity(),
                        i.getRejectionReason(),
                        i.getUnitPrice() != null ? i.getUnitPrice() : BigDecimal.ZERO,
                        i.getBatchNumber(),
                        i.getExpiryDate() != null ? i.getExpiryDate().toString() : null
                ))
                .toList();
        return new GoodsReceiptDto(
                g.getId(),
                g.getGrnNumber(),
                g.getPurchaseOrder().getId(),
                g.getPurchaseOrder().getPoNumber(),
                g.getVendor().getId(),
                g.getVendor().getBusinessName(),
                g.getVehicleNumber(),
                g.getChallanNumber(),
                g.getInvoiceNumber(),
                g.getReceivedDate() != null ? g.getReceivedDate().toString() : LocalDate.now().toString(),
                g.getReceivedByUser() != null ? g.getReceivedByUser().getFullName() : "Receiver",
                g.getStatus(),
                g.getNotes(),
                itemDtos,
                g.getCreatedAt() != null ? g.getCreatedAt().toString() : LocalDateTime.now().toString()
        );
    }
}
