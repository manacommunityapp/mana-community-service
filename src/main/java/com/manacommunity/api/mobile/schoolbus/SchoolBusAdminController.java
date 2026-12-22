package com.manacommunity.api.mobile.schoolbus;

import com.manacommunity.api.mobile.schoolbus.SchoolBusAdminService.AdminBusView;
import com.manacommunity.api.mobile.schoolbus.SchoolBusAdminService.BusRequest;
import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** The society office's school buses: add, edit and remove, with the crew's phone numbers. */
@RestController
@RequestMapping({"/api/school-bus/admin/buses", "/api/mobility/school-bus/admin/buses"})
@PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN')")
@RequiredArgsConstructor
public class SchoolBusAdminController {

    private final SchoolBusAdminService service;
    private final LoggedInUserService loggedInUserService;

    @GetMapping
    public List<AdminBusView> list(@AuthenticationPrincipal UserPrincipal principal) {
        return service.list(ErpTenantGuard.requireCommunityId(principal));
    }

    @PostMapping
    public ResponseEntity<AdminBusView> create(@RequestBody BusRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        var user = loggedInUserService.resolve(principal);
        if (user.getCommunity() == null) throw new IllegalStateException("Select a society first.");
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(user.getCommunity(), request));
    }

    @PutMapping("/{busId}")
    public AdminBusView update(@PathVariable Long busId, @RequestBody BusRequest request,
                               @AuthenticationPrincipal UserPrincipal principal) {
        return service.update(ErpTenantGuard.requireCommunityId(principal), busId, request);
    }

    @DeleteMapping("/{busId}")
    public ResponseEntity<Void> delete(@PathVariable Long busId, @AuthenticationPrincipal UserPrincipal principal) {
        service.delete(ErpTenantGuard.requireCommunityId(principal), busId);
        return ResponseEntity.noContent().build();
    }
}
