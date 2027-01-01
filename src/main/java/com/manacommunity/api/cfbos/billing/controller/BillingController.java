package com.manacommunity.api.cfbos.billing.controller;
import com.manacommunity.api.cfbos.billing.dto.*;
import com.manacommunity.api.cfbos.billing.entity.*;
import com.manacommunity.api.cfbos.billing.service.BillingService;
import com.manacommunity.api.cfbos.charge.dto.PropertyContext;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController("cfbosBillingController")
@RequestMapping("/api/cfbos/billing")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('Manage Finance') or hasAuthority('Admin') or hasAuthority('Finance Admin')")
public class BillingController {
    private final BillingService billingService;

    // A billing run need not name a society, so only a platform administrator can work with them.
    @PostMapping({"/runs", "/runs/generate"})
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<BillingRunResponse> executeBillingRun(
            @RequestBody BillingRunRequest request,
            @RequestParam(required = false) List<PropertyContext> properties) {
        List<PropertyContext> props = properties != null ? properties : List.of();
        return ResponseEntity.ok(billingService.runBilling(request, props));
    }

    @GetMapping("/runs/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<BillingRunResponse> getBillingRun(@PathVariable Long id) {
        return ResponseEntity.ok(billingService.getBillingRunById(id));
    }

    @GetMapping("/runs")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<List<BillingRunResponse>> getAllRuns() {
        return ResponseEntity.ok(billingService.getAllBillingRuns());
    }

    @GetMapping("/schedules")
    public ResponseEntity<List<BillingSchedule>> getSchedules() {
        return ResponseEntity.ok(billingService.getAllSchedules());
    }

    @GetMapping("/charge-heads")
    public ResponseEntity<List<ChargeHead>> getChargeHeads() {
        return ResponseEntity.ok(billingService.getAllChargeHeads());
    }

    @GetMapping("/charge-types")
    public ResponseEntity<List<ChargeType>> getChargeTypes() {
        return ResponseEntity.ok(billingService.getAllChargeTypes());
    }
}
