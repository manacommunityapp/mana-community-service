package com.manacommunity.api.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import com.manacommunity.api.dto.InvoiceCategoryDto;
import com.manacommunity.api.service.InvoiceCategoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import com.manacommunity.api.user.security.UserPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;

@RestController
@RequestMapping("/api/finance/categories")
@RequiredArgsConstructor
public class InvoiceCategoryController {

    private final InvoiceCategoryService service;

    @GetMapping
    public ResponseEntity<List<InvoiceCategoryDto>> list(@AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = principal.getCommunityId();
        return ResponseEntity.ok(service.listCategories(communityId));
    }

    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','TREASURER','ACCOUNTANT') or hasAuthority('Manage Finance')")
    @PostMapping
    public ResponseEntity<InvoiceCategoryDto> create(@RequestBody InvoiceCategoryDto dto,
                                                     @AuthenticationPrincipal UserPrincipal principal) {
        dto.setId(null);
        dto.setCommunityId(principal.getCommunityId());
        return ResponseEntity.status(HttpStatus.CREATED).body(service.saveCategory(dto));
    }

    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','TREASURER','ACCOUNTANT') or hasAuthority('Manage Finance')")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        service.deleteCategory(id);
        return ResponseEntity.noContent().build();
    }
}
