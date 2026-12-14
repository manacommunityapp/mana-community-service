package com.manacommunity.api.booking.service;

import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.booking.dto.MaintenanceRequest;
import com.manacommunity.api.booking.dto.MaintenanceResponse;
import com.manacommunity.api.booking.entity.Resource;
import com.manacommunity.api.booking.entity.ResourceMaintenance;
import com.manacommunity.api.booking.entity.enums.MaintenanceStatus;
import com.manacommunity.api.booking.entity.enums.MaintenanceType;
import com.manacommunity.api.booking.repository.ResourceMaintenanceRepository;
import com.manacommunity.api.booking.repository.ResourceRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Service("bookingMaintenanceService")
@RequiredArgsConstructor
public class MaintenanceService {

    private static final int MAX_RECURRING_MAINTENANCE_OCCURRENCES = 12;

    private final ResourceMaintenanceRepository maintenanceRepo;
    private final ResourceRepository resourceRepo;

    @Transactional(readOnly = true)
    public List<MaintenanceResponse> getMaintenanceRecords(Long communityId, Long resourceId) {
        if (resourceId != null) {
            return maintenanceRepo.findByResourceIdAndStatusInOrderByStartDateAsc(
                    resourceId, List.of(MaintenanceStatus.PLANNED, MaintenanceStatus.IN_PROGRESS))
                    .stream().map(this::toResponse).toList();
        }
        return maintenanceRepo.findByCommunityIdOrderByStartDateDesc(communityId)
                .stream().map(this::toResponse).toList();
    }

    @Transactional
    public MaintenanceResponse createMaintenance(MaintenanceRequest req, AppUser user, Community community) {
        Resource resource = resourceRepo.findById(req.getResourceId())
                .orElseThrow(() -> new IllegalArgumentException("Resource not found: " + req.getResourceId()));

        LocalDateTime startDate = LocalDateTime.parse(req.getStartDate());
        LocalDateTime endDate = LocalDateTime.parse(req.getEndDate());

        if (!endDate.isAfter(startDate)) {
            throw new IllegalArgumentException("End date must be after start date");
        }

        List<ResourceMaintenance> overlapping = maintenanceRepo.findOverlapping(
                resource.getId(), startDate, endDate);
        if (!overlapping.isEmpty()) {
            throw new IllegalStateException("Maintenance window overlaps with existing schedule");
        }

        boolean recurring = Boolean.TRUE.equals(req.getIsRecurring());
        ResourceMaintenance maintenance = ResourceMaintenance.builder()
                .resource(resource)
                .startDate(startDate)
                .endDate(endDate)
                .reason(req.getReason())
                .maintenanceType(MaintenanceType.valueOf(req.getMaintenanceType()))
                .status(MaintenanceStatus.PLANNED)
                .cost(req.getCost() != null ? BigDecimal.valueOf(req.getCost()) : null)
                .vendorName(req.getVendorName())
                .vendorContact(req.getVendorContact())
                .notes(req.getNotes())
                .isRecurring(recurring)
                .recurringPattern(req.getRecurringPattern())
                .community(community)
                .createdBy(user)
                .build();

        ResourceMaintenance savedParent = maintenanceRepo.save(maintenance);

        if (recurring && req.getRecurringPattern() != null && !req.getRecurringPattern().isBlank()) {
            expandRecurringMaintenance(savedParent, resource, req, user, community);
        }

        return toResponse(savedParent);
    }

    private void expandRecurringMaintenance(ResourceMaintenance parent, Resource resource,
                                            MaintenanceRequest req, AppUser user, Community community) {
        String pattern = req.getRecurringPattern().trim().toUpperCase();
        LocalDateTime nextStart = parent.getStartDate();
        LocalDateTime nextEnd = parent.getEndDate();

        for (int i = 1; i < MAX_RECURRING_MAINTENANCE_OCCURRENCES; i++) {
            nextStart = advanceDateTime(nextStart, pattern);
            nextEnd = advanceDateTime(nextEnd, pattern);
            if (nextStart == null) {
                break;
            }
            if (!maintenanceRepo.findOverlapping(resource.getId(), nextStart, nextEnd).isEmpty()) {
                continue;
            }
            ResourceMaintenance child = ResourceMaintenance.builder()
                    .resource(resource)
                    .startDate(nextStart)
                    .endDate(nextEnd)
                    .reason(parent.getReason())
                    .maintenanceType(parent.getMaintenanceType())
                    .status(MaintenanceStatus.PLANNED)
                    .cost(parent.getCost())
                    .vendorName(parent.getVendorName())
                    .vendorContact(parent.getVendorContact())
                    .notes(parent.getNotes())
                    .isRecurring(true)
                    .recurringPattern(pattern)
                    .parentMaintenanceId(parent.getId())
                    .community(community)
                    .createdBy(user)
                    .build();
            maintenanceRepo.save(child);
        }
    }

    private LocalDateTime advanceDateTime(LocalDateTime dt, String pattern) {
        return switch (pattern) {
            case "DAILY" -> dt.plusDays(1);
            case "WEEKLY" -> dt.plusWeeks(1);
            case "BIWEEKLY" -> dt.plusWeeks(2);
            case "MONTHLY" -> dt.plusMonths(1);
            default -> null;
        };
    }

    @Transactional
    public MaintenanceResponse updateMaintenance(Long id, MaintenanceRequest req) {
        return updateMaintenance(id, req, null);
    }

    @Transactional
    public MaintenanceResponse updateMaintenance(Long id, MaintenanceRequest req, Long communityId) {
        ResourceMaintenance maintenance = maintenanceRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Maintenance record not found: " + id));
        assertMaintenanceCommunity(maintenance, communityId);

        if (req.getStartDate() != null) maintenance.setStartDate(LocalDateTime.parse(req.getStartDate()));
        if (req.getEndDate() != null) maintenance.setEndDate(LocalDateTime.parse(req.getEndDate()));
        if (req.getReason() != null) maintenance.setReason(req.getReason());
        if (req.getMaintenanceType() != null) {
            maintenance.setMaintenanceType(MaintenanceType.valueOf(req.getMaintenanceType()));
        }
        if (req.getCost() != null) maintenance.setCost(BigDecimal.valueOf(req.getCost()));
        if (req.getVendorName() != null) maintenance.setVendorName(req.getVendorName());
        if (req.getVendorContact() != null) maintenance.setVendorContact(req.getVendorContact());
        if (req.getNotes() != null) maintenance.setNotes(req.getNotes());

        return toResponse(maintenanceRepo.save(maintenance));
    }

    @Transactional
    public void deleteMaintenance(Long id) {
        deleteMaintenance(id, null);
    }

    @Transactional
    public void deleteMaintenance(Long id, Long communityId) {
        ResourceMaintenance maintenance = maintenanceRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Maintenance record not found: " + id));
        assertMaintenanceCommunity(maintenance, communityId);
        maintenanceRepo.delete(maintenance);
    }

    private void assertMaintenanceCommunity(ResourceMaintenance maintenance, Long communityId) {
        if (communityId == null) {
            AccessRules.requirePlatformAdminWithoutSociety("Maintenance record");
            return;
        }
        Long ownerId = maintenance.getCommunity() != null ? maintenance.getCommunity().getId() : null;
        if (!communityId.equals(ownerId)) {
            throw new org.springframework.security.access.AccessDeniedException("Maintenance record belongs to another community");
        }
    }

    private MaintenanceResponse toResponse(ResourceMaintenance m) {
        return MaintenanceResponse.builder()
                .id(m.getId())
                .resourceId(m.getResource().getId())
                .resourceName(m.getResource().getName())
                .startDate(m.getStartDate().toString())
                .endDate(m.getEndDate().toString())
                .reason(m.getReason())
                .maintenanceType(m.getMaintenanceType())
                .status(m.getStatus())
                .cost(m.getCost())
                .vendorName(m.getVendorName())
                .vendorContact(m.getVendorContact())
                .notes(m.getNotes())
                .isRecurring(m.isRecurring())
                .createdAt(m.getCreatedAt() != null ? m.getCreatedAt().toString() : null)
                .build();
    }
}
