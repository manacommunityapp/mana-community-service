package com.manacommunity.api.vendor.dto;

import java.math.BigDecimal;
import java.util.List;

public final class VmsProcurementDtos {

    private VmsProcurementDtos() {}

    public record PurchaseRequestDto(
            Long id,
            String requestNumber,
            String title,
            String description,
            String category,
            BigDecimal estimatedAmount,
            String priority,
            String status,
            String requestedBy,
            String approvedBy,
            String approvalNotes,
            String createdAt
    ) {}

    public record CreatePurchaseRequestCommand(
            String title,
            String description,
            String category,
            BigDecimal estimatedAmount,
            String priority
    ) {}

    public record QuotationDto(
            Long id,
            Long purchaseRequestId,
            String quotationNumber,
            Long vendorId,
            String vendorName,
            BigDecimal totalAmount,
            Integer deliveryTimelineDays,
            String paymentTerms,
            String validUntil,
            String status,
            String notes,
            String createdAt
    ) {}

    public record CreateQuotationCommand(
            Long purchaseRequestId,
            Long vendorId,
            BigDecimal totalAmount,
            Integer deliveryTimelineDays,
            String paymentTerms,
            String notes
    ) {}

    public record PurchaseOrderItemDto(
            Long id,
            String itemName,
            String description,
            String hsnCode,
            BigDecimal quantity,
            String unitOfMeasure,
            BigDecimal unitPrice,
            BigDecimal taxPercent,
            BigDecimal totalAmount,
            BigDecimal receivedQuantity
    ) {}

    public record PurchaseOrderDto(
            Long id,
            String poNumber,
            Long vendorId,
            String vendorName,
            Long quotationId,
            String orderDate,
            String deliveryDueDate,
            String billingAddress,
            String shippingAddress,
            BigDecimal subtotal,
            BigDecimal taxAmount,
            BigDecimal totalAmount,
            String status,
            String notes,
            List<PurchaseOrderItemDto> items,
            String createdAt
    ) {}

    public record CreatePurchaseOrderCommand(
            Long vendorId,
            Long quotationId,
            String deliveryDueDate,
            String shippingAddress,
            BigDecimal subtotal,
            BigDecimal taxAmount,
            BigDecimal totalAmount,
            String notes,
            List<PurchaseOrderItemDto> items
    ) {}

    public record GoodsReceiptItemDto(
            Long id,
            Long poItemId,
            String itemName,
            BigDecimal orderedQuantity,
            BigDecimal receivedQuantity,
            BigDecimal acceptedQuantity,
            BigDecimal rejectedQuantity,
            String rejectionReason,
            BigDecimal unitPrice,
            String batchNumber,
            String expiryDate
    ) {}

    public record GoodsReceiptDto(
            Long id,
            String grnNumber,
            Long purchaseOrderId,
            String poNumber,
            Long vendorId,
            String vendorName,
            String vehicleNumber,
            String challanNumber,
            String invoiceNumber,
            String receivedDate,
            String receivedBy,
            String status,
            String remarks,
            List<GoodsReceiptItemDto> items,
            String createdAt
    ) {}

    public record CreateGoodsReceiptCommand(
            Long purchaseOrderId,
            String vehicleNumber,
            String challanNumber,
            String invoiceNumber,
            String remarks,
            List<GoodsReceiptItemDto> items
    ) {}

    public record ThreeWayMatchLineResultDto(
            Long poItemId,
            String itemName,
            BigDecimal poQuantity,
            BigDecimal grnAcceptedQuantity,
            BigDecimal invoiceQuantity,
            BigDecimal poUnitPrice,
            BigDecimal invoiceUnitPrice,
            String status,
            String remarks
    ) {}

    public record ThreeWayMatchResultDto(
            Long invoiceId,
            String invoiceNumber,
            Long purchaseOrderId,
            String poNumber,
            boolean matched,
            BigDecimal totalPoAmount,
            BigDecimal totalGrnAmount,
            BigDecimal totalInvoiceAmount,
            boolean quantityDiscrepancy,
            boolean priceDiscrepancy,
            String notes,
            List<ThreeWayMatchLineResultDto> lineMatches
    ) {}
}
