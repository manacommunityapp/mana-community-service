package com.manacommunity.api.finance.controller;

import com.manacommunity.api.finance.entity.LedgerCustomer;
import com.manacommunity.api.finance.service.LedgerCustomerService;
import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.manacommunity.api.constants.permissions.AdminPermissions.VIEW_ADMIN;

@RestController
@RequestMapping("/api/finance/customers")
@RequiredArgsConstructor
public class FinanceCustomerController {

    private final LedgerCustomerService service;
    private final PermissionCheckService permissionCheckService;

    @GetMapping
    public ResponseEntity<List<LedgerCustomer>> getAll(@AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_ADMIN);
        return ResponseEntity.ok(service.getAll(ErpTenantGuard.requireCommunityId(principal)));
    }

    @PostMapping
    public ResponseEntity<LedgerCustomer> create(@RequestBody LedgerCustomer body,
                                                 @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_ADMIN);
        return ResponseEntity.ok(service.create(body, ErpTenantGuard.requireCommunityId(principal)));
    }

    @PutMapping("/{id}")
    public ResponseEntity<LedgerCustomer> update(@PathVariable Long id, @RequestBody LedgerCustomer body,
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
