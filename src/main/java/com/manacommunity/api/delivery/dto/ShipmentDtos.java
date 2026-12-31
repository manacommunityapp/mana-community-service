package com.manacommunity.api.delivery.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.math.BigDecimal;
import java.util.List;

/**
 * Request and response contracts aligned with mobile {@code shipment.ts}, web {@code DispatchCenterPage},
 * Resident {@code OrdersPage}, and Operations {@code ParcelDeskPage}.
 */
public final class ShipmentDtos {

    private ShipmentDtos() {}

    public record ShipmentLineItemDto(
            String id,
            String sku,
            String name,
            String variant,
            int quantity,
            int pickedQuantity,
            double unitPrice,
            String batchNumber,
            String expiryDate,
            Boolean requiresColdChain,
            boolean packed
    ) {}

    public record ShipmentDocumentDto(
            String kind,
            String format,
            int version,
            String documentUrl,
            String generatedAt,
            int printCount,
            String lastPrintedAt,
            String lastReprintReason
    ) {}

    public record ShipmentScanEventDto(
            String id,
            String shipmentId,
            String status,
            String label,
            String actorRole,
            String actorName,
            String scannerMode,
            String locationLabel,
            String occurredAt,
            String note,
            @JsonProperty("isStaffOnly") boolean isStaffOnly
    ) {}

    public record ShipmentView(
            String shipmentId,
            String orderId,
            String orderNumber,
            String suborderId,
            Long vendorId,
            String vendorName,
            Long communityId,
            String routeId,
            String batchId,
            String identityMode,
            String carrierCode,
            String carrierName,
            String awbNumber,
            String packageQrToken,
            String packageShortCode,
            String pairingState,
            String status,
            String orderStatus,
            String slaDeadlineIso,
            String destinationType,
            String recipientName,
            String recipientFlat,
            String recipientPhone,
            String deliveryWindow,
            String paymentMode,
            double codAmount,
            @JsonProperty("isPerishable") boolean isPerishable,
            String shelfNumber,
            List<ShipmentLineItemDto> items,
            List<ShipmentDocumentDto> documents,
            List<ShipmentScanEventDto> events,
            String stockFlaggedReason,
            String failureReason,
            int attemptCount
    ) {}

    public record DispatchBatchView(
            String batchId,
            String manifestCode,
            Long vendorId,
            String vendorName,
            String routeLabel,
            String carrierCode,
            String carrierName,
            List<String> shipmentIds,
            int requiredCount,
            int scannedCount,
            int exceptionCount,
            double totalCodAmount,
            String status,
            String pickupAgentName,
            String pickupAgentDeviceId,
            String handedOverAt,
            String manifestDocumentUrl,
            String createdAt
    ) {}

    public record FieldLoadScanItemView(
            String shipmentId,
            String orderNumber,
            String primaryCode,
            String packageQrToken,
            String recipientName,
            String recipientFlat,
            String deliveryWindow,
            double codAmount,
            @JsonProperty("isPerishable") boolean isPerishable,
            String loadState,
            String scannedAt
    ) {}

    public record FlagOrderRequest(
            @NotBlank String action,
            @NotBlank String reason
    ) {}

    public record PackChecklistRequest(
            List<String> packedItemIds,
            boolean coldChainVerified
    ) {}

    public record GenerateDocumentRequest(
            @NotBlank String documentKind,
            @NotBlank String format
    ) {}

    public record PrintEventRequest(
            @NotBlank String documentKind,
            @NotBlank String format,
            int copies,
            String reprintReason
    ) {}

    public record PairDualScanRequest(
            @NotBlank String awbOrShipmentCode,
            @NotBlank String packageQrToken,
            @NotBlank String scannerMode,
            String overrideReason,
            String idempotencyKey
    ) {}

    public record CreateBatchRequest(
            @NotEmpty List<String> shipmentIds,
            String carrierCode,
            String routeLabel,
            String idempotencyKey
    ) {}

    public record ConfirmHandoverRequest(
            @NotBlank String pickupAgentName,
            String pickupAgentDeviceId,
            String notes,
            String idempotencyKey
    ) {}

    public record ReturnIntakeRequest(
            String shipmentId,
            @NotBlank String condition,
            String notes
    ) {}

    public record FieldLoadScanRequest(
            @NotBlank String shipmentId,
            @NotBlank String scannedCode,
            String scannerMode,
            String idempotencyKey
    ) {}

    public record FieldDeliveryProofRequest(
            @NotBlank String shipmentId,
            @NotBlank String verificationMode,
            @NotBlank String tokenOrOtp,
            @NotBlank String recipientName,
            @NotBlank String recipientRelation,
            String proofPhotoUri,
            Double latitude,
            Double longitude,
            BigDecimal codCollectedAmount,
            String captureReason,
            String idempotencyKey,
            String occurredAt
    ) {}

    public record FieldFailedAttemptRequest(
            @NotBlank String shipmentId,
            @NotBlank String reasonCode,
            @NotBlank String notes,
            int callAttempts,
            @NotBlank String nextAction,
            String idempotencyKey,
            String occurredAt
    ) {}

    public record FieldActionResult(
            String status,
            boolean synced
    ) {}

    public record CreateShipmentRequest(
            @NotBlank String orderId,
            String orderNumber,
            Long vendorId,
            String vendorName,
            Long buyerUserId,
            String identityMode,
            String carrierCode,
            String carrierName,
            String awbNumber,
            String packageQrToken,
            String destinationType,
            @NotBlank String recipientName,
            @NotBlank String recipientFlat,
            String recipientPhone,
            String deliveryWindow,
            String paymentMode,
            BigDecimal codAmount,
            boolean perishable,
            List<ShipmentLineItemDto> items
    ) {}

    public record BatchVerifyRequest(
            String manifestCode,
            String entryCode,
            String gateId
    ) {}

    public record BatchVerifyResponse(
            boolean success,
            boolean allowed,
            String manifestCode,
            String status,
            int requiredCount,
            int scannedCount,
            String message
    ) {}
}
