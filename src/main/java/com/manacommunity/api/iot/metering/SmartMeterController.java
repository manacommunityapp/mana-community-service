package com.manacommunity.api.iot.metering;

import com.manacommunity.api.iot.metering.dto.MeteringDtos.*;
import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.user.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/v1/iot/metering")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','TREASURER','ACCOUNTANT','STAFF')")
public class SmartMeterController {

    private final SmartMeterService meterService;

    @PostMapping("/meters/register")
    public ResponseEntity<SmartMeterDto> registerMeter(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody RegisterMeterRequest request) {
        request.setCommunityId(ErpTenantGuard.resolveScopedCommunityId(principal, request.getCommunityId()));
        return ResponseEntity.ok(meterService.registerMeter(request));
    }

    @PostMapping("/telemetry/ingest")
    public ResponseEntity<IngestTelemetryResult> ingestTelemetry(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody IngestTelemetryRequest request) {
        Long meterCommunityId = meterService.resolveMeterCommunityIdBySerial(request.getMeterSerialNumber());
        ErpTenantGuard.requireSameCommunity(principal, meterCommunityId);
        return ResponseEntity.ok(meterService.ingestTelemetry(request));
    }

    @PostMapping("/telemetry/modbus-batch")
    public ResponseEntity<List<IngestTelemetryResult>> ingestModbusBatch(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody ModbusTelemetryBatchRequest request) {
        if (request.getReadings() != null) {
            for (IngestTelemetryRequest reading : request.getReadings()) {
                Long meterCommunityId = meterService.resolveMeterCommunityIdBySerial(reading.getMeterSerialNumber());
                ErpTenantGuard.requireSameCommunity(principal, meterCommunityId);
            }
        }
        return ResponseEntity.ok(meterService.ingestBatch(request));
    }

    @GetMapping("/community/{communityId}")
    public ResponseEntity<List<SmartMeterDto>> getCommunityMeters(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long communityId) {
        Long scopedCommunityId = ErpTenantGuard.resolveScopedCommunityId(principal, communityId);
        return ResponseEntity.ok(meterService.getMetersForCommunity(scopedCommunityId));
    }

    @GetMapping("/community/{communityId}/consumption")
    public ResponseEntity<List<UtilityConsumptionSummaryDto>> getConsumptionSummary(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long communityId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        Long scopedCommunityId = ErpTenantGuard.resolveScopedCommunityId(principal, communityId);
        return ResponseEntity.ok(meterService.getConsumptionSummary(scopedCommunityId, from, to));
    }

    @GetMapping("/readings/{meterId}")
    public ResponseEntity<Page<MeterTelemetryReading>> getReadings(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long meterId,
            Pageable pageable) {
        ErpTenantGuard.requireSameCommunity(principal, meterService.resolveMeterCommunityId(meterId));
        return ResponseEntity.ok(meterService.getReadingsForMeter(meterId, pageable));
    }

    @PostMapping("/billing/{meterId}/close-month")
    public ResponseEntity<MeterBillingCycleDto> closeMonth(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long meterId,
            @RequestParam String billingMonth) {
        ErpTenantGuard.requireSameCommunity(principal, meterService.resolveMeterCommunityId(meterId));
        return ResponseEntity.ok(meterService.closeMonthlyBillingCycle(meterId, billingMonth));
    }

    @PostMapping("/billing/cfbos-sync/{communityId}")
    public ResponseEntity<List<MeterBillingCycleDto>> syncToCfbos(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long communityId,
            @RequestParam String billingMonth) {
        Long scopedCommunityId = ErpTenantGuard.resolveScopedCommunityId(principal, communityId);
        return ResponseEntity.ok(meterService.syncMonthlyBillingToCfbos(scopedCommunityId, billingMonth));
    }
}
