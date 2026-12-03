package com.manacommunity.api.finance.controller;

import com.manacommunity.api.finance.dto.FinancePurchaseDto;
import com.manacommunity.api.finance.service.FinancePurchaseService;
import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.manacommunity.api.constants.permissions.AdminPermissions.VIEW_ADMIN;

/** Dedicated REST API for the Expense → Stock Purchases menu. */
@RestController
@RequestMapping("/api/finance/purchases")
@RequiredArgsConstructor
public class FinancePurchaseController {

    private final FinancePurchaseService service;
    private final PermissionCheckService permissionCheckService;

    @GetMapping
    public ResponseEntity<List<FinancePurchaseDto>> getAll(
            @RequestParam(required = false) String status,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_ADMIN);
        return ResponseEntity.ok(service.getAll(status, ErpTenantGuard.requireCommunityId(principal)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<FinancePurchaseDto> get(@PathVariable Long id,
                                                  @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_ADMIN);
        return ResponseEntity.ok(service.get(id, ErpTenantGuard.requireCommunityId(principal)));
    }

    @PostMapping
    public ResponseEntity<FinancePurchaseDto> create(@RequestBody FinancePurchaseDto body,
                                                     @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_ADMIN);
        return ResponseEntity.ok(service.create(body, ErpTenantGuard.requireCommunityId(principal)));
    }

    @PutMapping("/{id}")
    public ResponseEntity<FinancePurchaseDto> update(@PathVariable Long id, @RequestBody FinancePurchaseDto body,
                                                     @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_ADMIN);
        return ResponseEntity.ok(service.update(id, body, ErpTenantGuard.requireCommunityId(principal)));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id,
                                       @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_ADMIN);
        service.delete(id, ErpTenantGuard.requireCommunityId(principal));
        return ResponseEntity.noContent().build();
    }
}
