package com.manacommunity.api.cfbos.penalty.controller;

import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.cfbos.penalty.dto.PenaltyDto;
import com.manacommunity.api.cfbos.penalty.entity.PenaltyConfig;
import com.manacommunity.api.cfbos.penalty.service.PenaltyService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/cfbos/penalties")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('Manage Finance') or hasAuthority('Admin') or hasAuthority('Finance Admin')")
public class PenaltyController {

    private final PenaltyService penaltyService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.user.repository.AppUserRepository userRepository;

    @PostMapping("/assess/invoice/{invoiceId}")
    public ResponseEntity<PenaltyDto> assess(@PathVariable Long invoiceId) {
        return penaltyService.assessPenalty(invoiceId)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.noContent().build());
    }

    @GetMapping("/resident/{residentId}")
    public ResponseEntity<List<PenaltyDto>> getByResident(@PathVariable Long residentId) {
        if (userRepository != null) {
            AccessRules.requireCallersSociety(userRepository.findById(residentId)
                    .map(u -> u.getCommunity() == null ? null : u.getCommunity().getId())
                    .orElse(null), "Resident");
        }
        return ResponseEntity.ok(penaltyService.getPenaltiesForResident(residentId));
    }

    @GetMapping("/config")
    public ResponseEntity<PenaltyConfig> getConfig() {
        return penaltyService.getActiveConfig()
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    // The penalty rules are shared by every society.
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @PostMapping("/config")
    public ResponseEntity<PenaltyConfig> saveConfig(@RequestBody PenaltyConfig config) {
        return ResponseEntity.ok(penaltyService.saveConfig(config));
    }
}
