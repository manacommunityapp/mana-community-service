package com.manacommunity.api.helpdesk.controller;

import com.manacommunity.api.helpdesk.entity.EscalationRule;
import com.manacommunity.api.helpdesk.entity.HelpdeskTicket;
import com.manacommunity.api.helpdesk.entity.Technician;
import com.manacommunity.api.helpdesk.entity.TowerDistance;
import com.manacommunity.api.helpdesk.repository.EscalationRuleRepository;
import com.manacommunity.api.helpdesk.repository.HelpdeskTicketRepository;
import com.manacommunity.api.helpdesk.repository.TechnicianRepository;
import com.manacommunity.api.helpdesk.repository.TowerDistanceRepository;
import com.manacommunity.api.helpdesk.service.DuplicateClusteringService;
import com.manacommunity.api.helpdesk.service.SlaEscalationService;
import com.manacommunity.api.helpdesk.service.TechnicianDispatchService;
import com.manacommunity.api.rbac.service.CrossSocietyTenantGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/helpdesk-sla")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class HelpdeskSlaController {

    private final SlaEscalationService slaService;
    private final DuplicateClusteringService clusteringService;
    private final TechnicianDispatchService dispatchService;
    private final HelpdeskTicketRepository ticketRepository;
    private final EscalationRuleRepository ruleRepository;
    private final TechnicianRepository technicianRepository;
    private final TowerDistanceRepository distanceRepository;
    private final CrossSocietyTenantGuard tenantGuard;

    // === SLA Ticket Lifecycle ===

    @PostMapping("/tickets")
    public ResponseEntity<HelpdeskTicket> createTicketWithSla(@RequestBody HelpdeskTicket ticket) {
        tenantGuard.assertMatchesActiveTenant(ticket.getCommunityId());
        HelpdeskTicket created = slaService.createTicket(ticket);
        clusteringService.detectAndCluster(created);
        return ResponseEntity.ok(created);
    }

    @GetMapping("/tickets")
    @PreAuthorize("hasAuthority('Manage Tickets') or hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','MANAGER')")
    public ResponseEntity<List<HelpdeskTicket>> getTickets(@RequestParam Long communityId) {
        tenantGuard.assertMatchesActiveTenant(communityId);
        return ResponseEntity.ok(ticketRepository.findByCommunityId(communityId));
    }

    @GetMapping("/tickets/{id}")
    public ResponseEntity<HelpdeskTicket> getTicket(@PathVariable Long id) {
        return ticketRepository.findById(id)
                .map(ticket -> {
                    tenantGuard.assertMatchesActiveTenant(ticket.getCommunityId());
                    return ResponseEntity.ok(ticket);
                })
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/tickets/{id}/resolve")
    @PreAuthorize("hasAuthority('Manage Tickets') or hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','MANAGER','STAFF')")
    public ResponseEntity<HelpdeskTicket> resolveTicket(
            @PathVariable Long id, @RequestBody Map<String, String> body) {
        ticketRepository.findById(id).ifPresent(t -> tenantGuard.assertMatchesActiveTenant(t.getCommunityId()));
        return ResponseEntity.ok(slaService.resolveTicket(id, body.getOrDefault("resolutionNotes", "")));
    }

    // === SLA Escalation ===

    @PostMapping("/escalation/sweep")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')")
    public ResponseEntity<SlaEscalationService.EscalationSweepResult> runEscalationSweep() {
        return ResponseEntity.ok(slaService.runEscalationSweep());
    }

    @PostMapping("/escalation/pause-check")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')")
    public ResponseEntity<Map<String, String>> pauseOffHoursCheck() {
        slaService.pauseOffHoursTickets();
        return ResponseEntity.ok(Map.of("status", "Off-hours pause check completed"));
    }

    // === Duplicate Clustering ===

    @PostMapping("/clustering/detect")
    @PreAuthorize("hasAuthority('Manage Tickets') or hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','MANAGER')")
    public ResponseEntity<DuplicateClusteringService.ClusterResult> detectDuplicates(
            @RequestBody HelpdeskTicket ticket) {
        tenantGuard.assertMatchesActiveTenant(ticket.getCommunityId());
        return ResponseEntity.ok(clusteringService.detectAndCluster(ticket));
    }

    @GetMapping("/tickets/{id}/children")
    public ResponseEntity<List<HelpdeskTicket>> getChildTickets(@PathVariable Long id) {
        ticketRepository.findById(id).ifPresent(t -> tenantGuard.assertMatchesActiveTenant(t.getCommunityId()));
        return ResponseEntity.ok(ticketRepository.findByParentIncidentId(id));
    }

    // === Technician Dispatch ===

    @PostMapping("/tickets/{id}/assign")
    @PreAuthorize("hasAuthority('Manage Tickets') or hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','MANAGER')")
    public ResponseEntity<TechnicianDispatchService.DispatchResult> assignTechnician(@PathVariable Long id) {
        ticketRepository.findById(id).ifPresent(t -> tenantGuard.assertMatchesActiveTenant(t.getCommunityId()));
        return ResponseEntity.ok(dispatchService.assignTechnician(id));
    }

    @PostMapping("/tickets/{ticketId}/emergency-override/{technicianId}")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','MANAGER')")
    public ResponseEntity<TechnicianDispatchService.DispatchResult> emergencyOverride(
            @PathVariable Long ticketId, @PathVariable Long technicianId) {
        ticketRepository.findById(ticketId).ifPresent(t -> tenantGuard.assertMatchesActiveTenant(t.getCommunityId()));
        return ResponseEntity.ok(dispatchService.emergencyOverride(ticketId, technicianId));
    }

    @GetMapping("/technicians")
    @PreAuthorize("hasAuthority('Manage Tickets') or hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','MANAGER','STAFF')")
    public ResponseEntity<List<Technician>> getTechnicians(@RequestParam Long communityId) {
        tenantGuard.assertMatchesActiveTenant(communityId);
        return ResponseEntity.ok(dispatchService.getTechnicians(communityId));
    }

    // === Configuration ===

    @PostMapping("/escalation-rules")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')")
    public ResponseEntity<EscalationRule> createEscalationRule(@RequestBody EscalationRule rule) {
        tenantGuard.assertMatchesActiveTenant(rule.getCommunityId());
        return ResponseEntity.ok(ruleRepository.save(rule));
    }

    @GetMapping("/escalation-rules")
    @PreAuthorize("hasAuthority('Manage Tickets') or hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','MANAGER')")
    public ResponseEntity<List<EscalationRule>> getEscalationRules(
            @RequestParam Long communityId, @RequestParam String category) {
        tenantGuard.assertMatchesActiveTenant(communityId);
        return ResponseEntity.ok(ruleRepository
                .findByCommunityIdAndCategoryAndActiveTrueOrderByEscalationLevelAsc(communityId, category));
    }

    @PostMapping("/technicians")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')")
    public ResponseEntity<Technician> createTechnician(@RequestBody Technician technician) {
        tenantGuard.assertMatchesActiveTenant(technician.getCommunityId());
        return ResponseEntity.ok(technicianRepository.save(technician));
    }

    @PostMapping("/tower-distances")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')")
    public ResponseEntity<TowerDistance> createTowerDistance(@RequestBody TowerDistance distance) {
        tenantGuard.assertMatchesActiveTenant(distance.getCommunityId());
        return ResponseEntity.ok(distanceRepository.save(distance));
    }
}
