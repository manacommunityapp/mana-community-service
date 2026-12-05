package com.manacommunity.api.maintenance.amc;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.security.CommunityStaff;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Personal records are private to their owner; society records are visible to all and kept by staff. */
@RestController
@RequestMapping("/api/amc")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class ApplianceContractController {

    private static final String PERSONAL = "PERSONAL";
    private static final String SOCIETY = "SOCIETY";

    private final ApplianceContractRepository repository;
    private final LoggedInUserService loggedInUserService;

    public record ContractRequest(String itemName, String brand, String model, String serialNumber, String category,
                                  String scope, LocalDate purchaseDate, LocalDate warrantyExpiry,
                                  LocalDate amcStartDate, LocalDate amcExpiry, String amcVendor, String amcPhone,
                                  BigDecimal amcAmount, String notes) {
    }

    @GetMapping
    public List<ApplianceContract> list(@RequestParam(required = false) String scope,
                                        @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = CommunityStaff.communityOf(user);
        List<ApplianceContract> found = new ArrayList<>();
        if (scope == null || PERSONAL.equalsIgnoreCase(scope)) {
            found.addAll(repository.findByCommunityIdAndScopeAndOwnerUserIdOrderByIdDesc(communityId, PERSONAL, user.getId()));
        }
        if (scope == null || SOCIETY.equalsIgnoreCase(scope)) {
            found.addAll(repository.findByCommunityIdAndScopeOrderByIdDesc(communityId, SOCIETY));
        }
        return found;
    }

    @PostMapping
    @Transactional
    public ResponseEntity<ApplianceContract> create(@RequestBody ContractRequest request,
                                                    @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        if (request.itemName() == null || request.itemName().isBlank()) {
            throw new InvalidInputException("Item name is required.");
        }
        String scope = SOCIETY.equalsIgnoreCase(request.scope()) ? SOCIETY : PERSONAL;
        if (SOCIETY.equals(scope)) {
            CommunityStaff.require(user);
        }
        ApplianceContract contract = ApplianceContract.builder()
                .communityId(CommunityStaff.communityOf(user))
                .ownerUserId(user.getId())
                .scope(scope)
                .flatNumber(PERSONAL.equals(scope) ? user.getFlatNo() : null)
                .category("OTHER")
                .createdAt(LocalDateTime.now())
                .build();
        apply(contract, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(repository.save(contract));
    }

    @PutMapping("/{id}")
    @Transactional
    public ApplianceContract update(@PathVariable Long id, @RequestBody ContractRequest request,
                                    @AuthenticationPrincipal UserPrincipal principal) {
        ApplianceContract contract = editable(loggedInUserService.resolve(principal), id);
        apply(contract, request);
        return repository.save(contract);
    }

    @DeleteMapping("/{id}")
    @Transactional
    public ResponseEntity<Void> delete(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        repository.delete(editable(loggedInUserService.resolve(principal), id));
        return ResponseEntity.noContent().build();
    }

    private ApplianceContract editable(AppUser user, Long id) {
        Long communityId = CommunityStaff.communityOf(user);
        ApplianceContract contract = repository.findById(id)
                .filter(c -> communityId.equals(c.getCommunityId()))
                .filter(c -> SOCIETY.equals(c.getScope()) || c.getOwnerUserId().equals(user.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("ApplianceContract", id));
        if (SOCIETY.equals(contract.getScope())) {
            CommunityStaff.require(user);
        }
        return contract;
    }

    /** Copies only the fields that were sent, so a partial update leaves the rest alone. */
    private static void apply(ApplianceContract c, ContractRequest r) {
        if (r.itemName() != null && !r.itemName().isBlank()) c.setItemName(r.itemName().trim());
        if (r.category() != null) c.setCategory(r.category());
        if (r.brand() != null) c.setBrand(r.brand());
        if (r.model() != null) c.setModel(r.model());
        if (r.serialNumber() != null) c.setSerialNumber(r.serialNumber());
        if (r.purchaseDate() != null) c.setPurchaseDate(r.purchaseDate());
        if (r.warrantyExpiry() != null) c.setWarrantyExpiry(r.warrantyExpiry());
        if (r.amcStartDate() != null) c.setAmcStartDate(r.amcStartDate());
        if (r.amcExpiry() != null) c.setAmcExpiry(r.amcExpiry());
        if (r.amcVendor() != null) c.setAmcVendor(r.amcVendor());
        if (r.amcPhone() != null) c.setAmcPhone(r.amcPhone());
        if (r.amcAmount() != null) c.setAmcAmount(r.amcAmount());
        if (r.notes() != null) c.setNotes(r.notes());
    }
}
