package com.manacommunity.api.controller;

import com.manacommunity.api.analytics.model.CommunityInsight;
import com.manacommunity.api.analytics.repository.CommunityInsightRepository;
import com.manacommunity.api.cfbos.dashboard.dto.CommunityFinanceSummaryResponse;
import com.manacommunity.api.cfbos.dashboard.service.CommunityFinanceDashboardService;
import com.manacommunity.api.document.entity.DocAccessLevel;
import com.manacommunity.api.document.entity.Document;
import com.manacommunity.api.document.entity.DocumentStatus;
import com.manacommunity.api.document.repository.DocumentRepository;
import com.manacommunity.api.governance.entity.NocRequest;
import com.manacommunity.api.governance.repository.NocRequestRepository;
import com.manacommunity.api.model.CposCrmUnit;
import com.manacommunity.api.repository.CposCrmUnitRepository;
import com.manacommunity.api.resident.model.CommunityFlat;
import com.manacommunity.api.resident.repository.CommunityFlatRepository;
import com.manacommunity.api.tenancy.entity.TenantDocument;
import com.manacommunity.api.tenancy.entity.TenantRecord;
import com.manacommunity.api.tenancy.repository.TenantDocumentRepository;
import com.manacommunity.api.tenancy.repository.TenantRecordRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping({"/api/cpos", "/api/api/v1/cpos"})
@RequiredArgsConstructor
public class CposAliasController {

    private final LoggedInUserService loggedInUserService;
    private final NocRequestRepository nocRequestRepository;
    private final CommunityFlatRepository communityFlatRepository;
    private final CposCrmUnitRepository crmUnitRepository;
    private final TenantRecordRepository tenantRecordRepository;
    private final TenantDocumentRepository tenantDocumentRepository;
    private final DocumentRepository documentRepository;
    private final CommunityInsightRepository communityInsightRepository;
    private final CommunityFinanceDashboardService financeDashboardService;

    private static boolean isAdminOrManager(AppUser user) {
        if (user.getRole() == null) return false;
        String r = user.getRole().toUpperCase(Locale.ROOT);
        return r.contains("ADMIN") || r.contains("MANAGER");
    }

    private static <T> Map<String, Object> paged(List<T> all, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        int from = Math.min(safePage * safeSize, all.size());
        int to = Math.min(from + safeSize, all.size());
        int totalPages = all.isEmpty() ? 0 : (int) Math.ceil((double) all.size() / safeSize);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("content", all.subList(from, to));
        result.put("totalElements", all.size());
        result.put("totalPages", totalPages);
        result.put("page", safePage);
        result.put("size", safeSize);
        return result;
    }

    private static String extractTowerFromFlat(String unitNumber, String fallbackTower) {
        if (fallbackTower != null && !fallbackTower.isBlank()) return fallbackTower;
        if (unitNumber != null && unitNumber.contains("-")) {
            return "Tower " + unitNumber.substring(0, unitNumber.indexOf('-')).trim();
        }
        return "Tower A";
    }

    private static Map<String, Object> toNocMap(NocRequest noc, String defaultFlat, String defaultResident) {
        String rawDesc = noc.getDescription() != null ? noc.getDescription() : "";
        String unitNumber = defaultFlat != null ? defaultFlat : "";
        String scheduledDate = noc.getValidUntil() != null ? noc.getValidUntil().toString()
                : (noc.getCreatedAt() != null ? noc.getCreatedAt().toLocalDate().toString() : LocalDate.now().toString());
        if (rawDesc.startsWith("Unit ")) {
            int dotIdx = rawDesc.indexOf(" | ");
            if (dotIdx > 5) {
                unitNumber = rawDesc.substring(5, dotIdx).trim();
            }
        }
        String status = noc.getStatus() != null ? noc.getStatus() : "PENDING";
        String mappedStatus = "PENDING".equalsIgnoreCase(status) ? "PENDING_APPROVAL" : status.toUpperCase(Locale.ROOT);
        boolean cleared = "APPROVED".equalsIgnoreCase(status) || "COMPLETED".equalsIgnoreCase(status);

        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", String.valueOf(noc.getId()));
        row.put("unitNumber", unitNumber);
        row.put("residentName", defaultResident != null ? defaultResident : "Resident #" + noc.getResidentId());
        row.put("type", noc.getNocType() != null && noc.getNocType().toUpperCase(Locale.ROOT).contains("OUT") ? "MOVE_OUT" : "MOVE_IN");
        row.put("scheduledDate", scheduledDate);
        row.put("timeSlot", "10:00 AM - 01:00 PM");
        row.put("status", mappedStatus);
        row.put("securityDepositCleared", cleared);
        row.put("liftBookingConfirmed", cleared);
        row.put("notes", rawDesc);
        row.put("nocNumber", noc.getNocNumber());
        return row;
    }

    @GetMapping("/properties/mine")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> getMyProperties(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        List<TenantRecord> ownerTenants = tenantRecordRepository.findByOwnerIdAndStatusNot(
                user.getId(), TenantRecord.TenantStatus.MOVED_OUT);
        List<CommunityFlat> flats = communityFlatRepository.findByCommunityId(communityId);

        List<Map<String, Object>> result = new ArrayList<>();
        Set<String> seenUnits = new HashSet<>();

        for (TenantRecord tr : ownerTenants) {
            String unitNum = tr.getFlatNumber() != null ? tr.getFlatNumber() : (user.getFlatNo() != null ? user.getFlatNo() : "N/A");
            seenUnits.add(unitNum.toUpperCase(Locale.ROOT));
            Map<String, Object> property = new LinkedHashMap<>();
            property.put("id", "tenant-" + tr.getId());
            property.put("unitNumber", unitNum);
            property.put("tower", extractTowerFromFlat(unitNum, tr.getTowerName()));
            property.put("floor", 1);
            property.put("carpetAreaSqFt", 1400);
            property.put("configuration", "3BHK");
            property.put("ownershipType", "RENTED_OUT");
            property.put("ownerName", user.getFullName());
            property.put("communityId", communityId);
            property.put("communityName", user.getCommunity().getName());
            property.put("type", "RESIDENTIAL");
            property.put("status", "RENTED");

            Map<String, Object> tenantInfo = new LinkedHashMap<>();
            tenantInfo.put("name", tr.getTenantName());
            tenantInfo.put("phone", tr.getTenantPhone());
            tenantInfo.put("leaseStartDate", tr.getLeaseStartDate() != null ? tr.getLeaseStartDate().toString() : "");
            tenantInfo.put("leaseEndDate", tr.getLeaseEndDate() != null ? tr.getLeaseEndDate().toString() : "");
            tenantInfo.put("monthlyRent", tr.getMonthlyRent() != null ? tr.getMonthlyRent() : BigDecimal.ZERO);
            tenantInfo.put("depositAmount", tr.getDepositAmount() != null ? tr.getDepositAmount() : BigDecimal.ZERO);
            tenantInfo.put("policeVerificationDone", tr.getKycStatus() == TenantRecord.KycStatus.APPROVED);
            property.put("currentTenant", tenantInfo);
            property.put("estimatedMarketValue", "—");
            property.put("rentalYield", tr.getMonthlyRent() != null ? "Active Lease" : "—");
            property.put("parkingSlotsAssigned", List.of());
            result.add(property);
        }

        for (CommunityFlat flat : flats) {
            if (user.getFlatNo() != null && flat.getFlatNumber().equalsIgnoreCase(user.getFlatNo())
                    && !seenUnits.contains(flat.getFlatNumber().toUpperCase(Locale.ROOT))) {
                seenUnits.add(flat.getFlatNumber().toUpperCase(Locale.ROOT));
                Map<String, Object> property = new LinkedHashMap<>();
                property.put("id", "flat-" + flat.getId());
                property.put("unitNumber", flat.getFlatNumber());
                property.put("tower", extractTowerFromFlat(flat.getFlatNumber(), flat.getTowerBlock()));
                property.put("floor", flat.getFloorNumber() != null ? flat.getFloorNumber() : 1);
                property.put("carpetAreaSqFt", flat.getUdsSqft() != null ? flat.getUdsSqft().intValue() : 1200);
                property.put("configuration", "3BHK");
                property.put("ownershipType", "OWNER_OCCUPIED");
                property.put("ownerName", user.getFullName());
                property.put("communityId", communityId);
                property.put("communityName", user.getCommunity().getName());
                property.put("type", "RESIDENTIAL");
                property.put("status", "OCCUPIED");
                property.put("estimatedMarketValue", "—");
                property.put("rentalYield", "—");
                property.put("parkingSlotsAssigned", List.of());
                result.add(property);
            }
        }

        if (result.isEmpty()) {
            String unitNum = user.getFlatNo() != null ? user.getFlatNo() : "N/A";
            Map<String, Object> property = new LinkedHashMap<>();
            property.put("id", String.valueOf(user.getId()));
            property.put("unitNumber", unitNum);
            property.put("tower", extractTowerFromFlat(unitNum, null));
            property.put("floor", 1);
            property.put("carpetAreaSqFt", 1200);
            property.put("configuration", "3BHK");
            property.put("ownershipType", "OWNER_OCCUPIED");
            property.put("ownerName", user.getFullName());
            property.put("communityId", communityId);
            property.put("communityName", user.getCommunity().getName());
            property.put("type", "RESIDENTIAL");
            property.put("status", "OCCUPIED");
            property.put("estimatedMarketValue", "—");
            property.put("rentalYield", "—");
            property.put("parkingSlotsAssigned", List.of());
            result.add(property);
        }

        return ResponseEntity.ok(result);
    }

    @GetMapping("/nocs")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> getNocs(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        List<NocRequest> rows = isAdminOrManager(user)
                ? nocRequestRepository.findByCommunityIdOrderByCreatedAtDesc(communityId)
                : nocRequestRepository.findByResidentIdOrderByCreatedAtDesc(user.getId());
        List<Map<String, Object>> mapped = rows.stream()
                .map(n -> toNocMap(n, user.getFlatNo(),
                        Objects.equals(n.getResidentId(), user.getId()) ? user.getFullName() : "Resident #" + n.getResidentId()))
                .toList();
        return ResponseEntity.ok(paged(mapped, page, size));
    }

    @PostMapping("/nocs")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> requestNoc(
            @RequestBody Map<String, Object> request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        String unitNumber = request.get("unitNumber") != null ? String.valueOf(request.get("unitNumber")).trim() : (user.getFlatNo() != null ? user.getFlatNo() : "N/A");
        String type = request.get("type") != null ? String.valueOf(request.get("type")).trim().toUpperCase(Locale.ROOT) : "MOVE_IN";
        if (type.length() > 50) type = type.substring(0, 50);
        String scheduledDate = request.get("scheduledDate") != null ? String.valueOf(request.get("scheduledDate")).trim() : LocalDate.now().toString();
        String notes = request.get("notes") != null ? String.valueOf(request.get("notes")).trim() : "";

        LocalDate validUntil = null;
        try {
            validUntil = LocalDate.parse(scheduledDate.length() >= 10 ? scheduledDate.substring(0, 10) : scheduledDate);
        } catch (Exception ignored) {
            // Keep null if user entered a free-text date like "15 Nov 2026 (10 AM)"
        }

        String description = "Unit " + unitNumber + " | Date: " + scheduledDate + (notes.isBlank() ? "" : " | " + notes);
        NocRequest entity = NocRequest.builder()
                .communityId(user.getCommunity().getId())
                .residentId(user.getId())
                .nocType(type)
                .description(description)
                .status("PENDING")
                .nocNumber("NOC-" + user.getCommunity().getId() + "-" + System.currentTimeMillis())
                .validUntil(validUntil)
                .build();
        NocRequest saved = nocRequestRepository.save(entity);
        return ResponseEntity.ok(toNocMap(saved, unitNumber, user.getFullName()));
    }

    @GetMapping("/finance")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> getFinanceSummary(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        CommunityFinanceSummaryResponse summary = financeDashboardService.getSummary(user.getCommunity().getId());

        BigDecimal totalBilled = summary.getTotalBilled() != null ? summary.getTotalBilled() : BigDecimal.ZERO;
        BigDecimal totalCollected = summary.getTotalCollected() != null ? summary.getTotalCollected() : BigDecimal.ZERO;
        BigDecimal totalOutstanding = summary.getTotalOutstanding() != null ? summary.getTotalOutstanding() : BigDecimal.ZERO;
        BigDecimal totalExpenses = summary.getTotalExpenses() != null ? summary.getTotalExpenses() : BigDecimal.ZERO;

        Map<String, Object> finance = new LinkedHashMap<>();
        finance.put("totalRevenue", totalBilled);
        finance.put("pendingDues", totalOutstanding);
        finance.put("collected", totalCollected);
        finance.put("defaulters", summary.getOverdueInvoices());
        finance.put("collectionPercent", summary.getCollectionPercent());
        finance.put("totalRentalYield", summary.getCollectionPercent() != null ? summary.getCollectionPercent() + "% coll." : "—");
        finance.put("monthlyRevenue", totalCollected);
        finance.put("maintenanceDues", totalOutstanding);
        finance.put("netCashflow", totalCollected.subtract(totalExpenses));
        finance.put("taxDeductions", BigDecimal.ZERO);
        finance.put("period", summary.getPeriod() != null
                ? summary.getPeriod()
                : LocalDate.now().getMonth().toString() + " " + LocalDate.now().getYear());
        return ResponseEntity.ok(finance);
    }

    @GetMapping("/documents")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> getDocuments(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        List<Document> docs = documentRepository.findByCommunityIdAndStatusNot(communityId, DocumentStatus.DELETED)
                .stream()
                .filter(d -> isAdminOrManager(user)
                        || Objects.equals(d.getOwnerUserId(), user.getId())
                        || d.getAccessLevel() != DocAccessLevel.OWNER_ONLY)
                .toList();

        List<Map<String, Object>> mapped = docs.stream().map(d -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", String.valueOf(d.getId()));
            row.put("title", d.getTitle());
            row.put("category", d.getCategory() != null ? d.getCategory().name() : "OTHER");
            row.put("fileSize", d.getDescription() != null && !d.getDescription().isBlank() ? d.getDescription() : "Document");
            row.put("lastUpdated", d.getUpdatedAt() != null ? d.getUpdatedAt().atOffset(ZoneOffset.UTC).toLocalDate().toString() : "");
            row.put("documentUrl", "/api/documents/" + d.getId());
            return row;
        }).toList();
        return ResponseEntity.ok(paged(mapped, page, size));
    }

    @GetMapping("/ai-insights")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> getAiInsights(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        List<CommunityInsight> rows = communityInsightRepository
                .findByCommunityIdAndDismissedFalseOrderBySeverityAscGeneratedAtDesc(communityId);

        List<Map<String, Object>> mapped = rows.stream().map(ci -> {
            String rawType = ci.getInsightType() != null ? ci.getInsightType().toUpperCase(Locale.ROOT) : "VALUE";
            String uiType = rawType.contains("YIELD") ? "YIELD"
                    : (rawType.contains("LEASE") ? "LEASE"
                    : (rawType.contains("MAINT") ? "MAINTENANCE" : "VALUE"));
            int confidence = ci.getMetricValue() != null && ci.getMetricValue().intValue() > 0 && ci.getMetricValue().intValue() <= 100
                    ? ci.getMetricValue().intValue()
                    : 85;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", String.valueOf(ci.getId()));
            row.put("type", uiType);
            row.put("title", ci.getTitle());
            row.put("insight", ci.getDescription());
            row.put("recommendation", ci.getRecommendation() != null ? ci.getRecommendation() : "Review community metrics for details.");
            row.put("confidenceScore", confidence);
            return row;
        }).toList();

        Map<String, Object> insights = new LinkedHashMap<>();
        insights.put("communityId", communityId);
        insights.put("insights", mapped);
        insights.put("generatedAt", LocalDateTime.now().toString());
        return ResponseEntity.ok(insights);
    }

    private List<Map<String, Object>> buildFloorPlanUnits(Long communityId) {
        List<CposCrmUnit> crmUnits = crmUnitRepository.findByCommunityIdOrderByProjectNameAscTowerAscFloorNumberAscUnitNumberAsc(communityId);
        List<CommunityFlat> flats = communityFlatRepository.findByCommunityId(communityId);
        List<TenantRecord> activeTenants = tenantRecordRepository.findByCommunityIdAndStatus(communityId, TenantRecord.TenantStatus.ACTIVE);
        Map<String, TenantRecord> tenantByFlat = activeTenants.stream()
                .filter(t -> t.getFlatNumber() != null)
                .collect(Collectors.toMap(
                        t -> t.getFlatNumber().trim().toUpperCase(Locale.ROOT),
                        t -> t,
                        (a, b) -> a));

        List<Map<String, Object>> units = new ArrayList<>();
        Set<String> seenKeys = new HashSet<>();

        for (CposCrmUnit u : crmUnits) {
            String key = (u.getTower() + "::" + u.getUnitNumber()).toUpperCase(Locale.ROOT);
            seenKeys.add(key);
            TenantRecord tr = tenantByFlat.get(u.getUnitNumber().trim().toUpperCase(Locale.ROOT));
            String mappedStatus;
            if (tr != null) {
                mappedStatus = "RENTED";
            } else if ("AVAILABLE".equalsIgnoreCase(u.getStatus())) {
                mappedStatus = "VACANT";
            } else if ("SOFT_HOLD".equalsIgnoreCase(u.getStatus())) {
                mappedStatus = "UNDER_RENOVATION";
            } else {
                mappedStatus = "OCCUPIED";
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", "crm-unit-" + u.getId());
            row.put("unitNumber", u.getUnitNumber());
            row.put("tower", u.getTower());
            row.put("floor", u.getFloorNumber() != null ? u.getFloorNumber() : 1);
            row.put("configuration", u.getConfiguration() != null ? u.getConfiguration() : "3BHK");
            row.put("status", mappedStatus);
            if (tr != null) row.put("ownerName", tr.getTenantName());
            row.put("carpetAreaSqFt", u.getCarpetAreaSqft());
            units.add(row);
        }

        for (CommunityFlat f : flats) {
            String tower = extractTowerFromFlat(f.getFlatNumber(), f.getTowerBlock());
            String key = (tower + "::" + f.getFlatNumber()).toUpperCase(Locale.ROOT);
            if (seenKeys.contains(key)) continue;
            seenKeys.add(key);
            TenantRecord tr = tenantByFlat.get(f.getFlatNumber().trim().toUpperCase(Locale.ROOT));
            String mappedStatus = tr != null ? "RENTED" : ("VERIFIED".equalsIgnoreCase(f.getVerificationStatus()) ? "OCCUPIED" : "VACANT");
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", "flat-" + f.getId());
            row.put("unitNumber", f.getFlatNumber());
            row.put("tower", tower);
            row.put("floor", f.getFloorNumber() != null ? f.getFloorNumber() : 1);
            row.put("configuration", "Flat");
            row.put("status", mappedStatus);
            if (tr != null) row.put("ownerName", tr.getTenantName());
            row.put("carpetAreaSqFt", f.getUdsSqft() != null ? f.getUdsSqft().intValue() : null);
            units.add(row);
        }
        return units;
    }

    @GetMapping("/units")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> getUnits(
            @RequestParam(required = false) String tower,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        List<Map<String, Object>> filtered = buildFloorPlanUnits(user.getCommunity().getId()).stream()
                .filter(u -> tower == null || tower.isBlank() || tower.equalsIgnoreCase(String.valueOf(u.get("tower"))))
                .filter(u -> status == null || status.isBlank() || status.equalsIgnoreCase(String.valueOf(u.get("status"))))
                .toList();
        return ResponseEntity.ok(paged(filtered, page, size));
    }

    @GetMapping("/towers/summary")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> getTowersSummary(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        List<Map<String, Object>> units = buildFloorPlanUnits(user.getCommunity().getId());

        Map<String, List<Map<String, Object>>> byTower = units.stream()
                .collect(Collectors.groupingBy(u -> String.valueOf(u.get("tower")), LinkedHashMap::new, Collectors.toList()));

        List<Map<String, Object>> towerSummaries = new ArrayList<>();
        int totalOccupied = 0;

        for (Map.Entry<String, List<Map<String, Object>>> entry : byTower.entrySet()) {
            List<Map<String, Object>> group = entry.getValue();
            int floors = (int) group.stream().map(u -> ((Number) u.get("floor")).intValue()).distinct().count();
            int occ = (int) group.stream().filter(u -> "OCCUPIED".equals(u.get("status"))).count();
            int vac = (int) group.stream().filter(u -> "VACANT".equals(u.get("status"))).count();
            int rent = (int) group.stream().filter(u -> "RENTED".equals(u.get("status"))).count();
            totalOccupied += occ + rent;

            Map<String, Object> tw = new LinkedHashMap<>();
            tw.put("tower", entry.getKey());
            tw.put("totalFloors", Math.max(floors, 1));
            tw.put("totalUnits", group.size());
            tw.put("occupiedCount", occ);
            tw.put("vacantCount", vac);
            tw.put("rentedCount", rent);
            towerSummaries.add(tw);
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("towers", towerSummaries);
        summary.put("totalTowers", towerSummaries.size());
        summary.put("totalUnits", units.size());
        summary.put("occupiedUnits", totalOccupied);
        return ResponseEntity.ok(summary);
    }

    private static String mapKycDocType(TenantDocument.DocumentType dt) {
        if (dt == null) return "AADHAAR";
        return switch (dt) {
            case PAN_CARD -> "PAN";
            case OWNER_NOC, UTILITY_BILL -> "RENTAL_AGREEMENT";
            default -> dt.name();
        };
    }

    private static String mapKycDocStatus(TenantDocument.VerificationStatus st) {
        if (st == null) return "PENDING";
        return switch (st) {
            case APPROVED -> "VERIFIED";
            case REJECTED -> "REJECTED";
            case EXPIRED -> "EXPIRED";
            default -> "PENDING";
        };
    }

    @GetMapping("/tenants/kyc")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> getTenantsKyc(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        List<TenantRecord> tenants = tenantRecordRepository.findByCommunityIdOrderByCreatedAtDesc(user.getCommunity().getId());
        if (tenants.isEmpty()) {
            return ResponseEntity.ok(paged(List.of(), page, size));
        }
        Map<Long, TenantRecord> byId = tenants.stream().collect(Collectors.toMap(TenantRecord::getId, t -> t));
        List<TenantDocument> docs = tenantDocumentRepository.findByTenantRecordIdIn(new ArrayList<>(byId.keySet()));

        List<Map<String, Object>> mapped = docs.stream().map(doc -> {
            TenantRecord tr = byId.get(doc.getTenantRecordId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", String.valueOf(doc.getId()));
            row.put("tenantId", String.valueOf(doc.getTenantRecordId()));
            row.put("tenantName", tr != null && tr.getTenantName() != null ? tr.getTenantName() : "Tenant #" + doc.getTenantRecordId());
            row.put("unitNumber", tr != null && tr.getFlatNumber() != null ? tr.getFlatNumber() : "N/A");
            row.put("docType", mapKycDocType(doc.getDocumentType()));
            row.put("status", mapKycDocStatus(doc.getVerificationStatus()));
            row.put("documentNumber", doc.getOriginalFileName());
            row.put("verifiedAt", doc.getVerifiedAt() != null ? doc.getVerifiedAt().toLocalDate().toString() : null);
            row.put("expiryDate", doc.getDocumentExpiryDate() != null ? doc.getDocumentExpiryDate().toString() : null);
            row.put("notes", doc.getVerifierRemarks());
            return row;
        }).toList();
        return ResponseEntity.ok(paged(mapped, page, size));
    }

    @GetMapping("/tenants/kyc/summary")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> getTenantsKycSummary(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        List<TenantRecord> tenants = tenantRecordRepository.findByCommunityIdOrderByCreatedAtDesc(user.getCommunity().getId());
        long verified = tenants.stream().filter(t -> t.getKycStatus() == TenantRecord.KycStatus.APPROVED).count();
        long expired = tenants.stream().filter(t -> t.getKycStatus() == TenantRecord.KycStatus.EXPIRED).count();
        long rejected = tenants.stream().filter(t -> t.getKycStatus() == TenantRecord.KycStatus.REJECTED).count();
        long pending = Math.max(0, tenants.size() - verified - expired - rejected);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalTenants", tenants.size());
        summary.put("fullyVerified", verified);
        summary.put("pendingKyc", pending);
        summary.put("kycCompleted", verified);
        summary.put("kycPending", pending);
        summary.put("kycRejected", rejected);
        summary.put("expiredDocs", expired);
        return ResponseEntity.ok(summary);
    }
}
