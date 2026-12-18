package com.manacommunity.api.education.service;

import com.manacommunity.api.education.security.EducationPermission;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.manacommunity.api.education.service.EducationAccessSupport.*;

/**
 * Vendors, purchase requests (draft -> submitted -> approved -> ordered -> received, receipts post to inventory stock),
 * and the asset register with maintenance scheduling.
 *
 * <p>Who can do what: any active staff member (not a guardian) can raise and submit a request; only an administrator who
 * did not raise it approves or rejects; administrators and FINANCE_OFFICER place orders; administrators, FINANCE_OFFICER
 * and STAFF record goods received.
 */
@Service
@RequiredArgsConstructor
public class EducationProcurementService {
    private static final Set<String> ASSET_STATUS = Set.of("IN_USE", "IN_STORE", "UNDER_MAINTENANCE", "RETIRED");
    private static final Set<String> MAINT_KINDS = Set.of("PREVENTIVE", "REPAIR", "CALIBRATION", "OTHER");

    private final JdbcTemplate jdbc;
    private final EducationAccessSupport access;
    private final EducationModuleGateService gate;

    private long scope(UserPrincipal actor, long institutionId, String module) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, module);
        return cid;
    }

    private void requireStaffMember(UserPrincipal actor, long institutionId) {
        if (!access.superAdmin(actor) && access.roleOrNull(actor, institutionId) == null) throw forbidden("Active institution staff membership is required");
    }

    // ================================================================== vendors

    @Transactional
    public Map<String, Object> createVendor(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long cid = scope(actor, institutionId, "PROCUREMENT");
        access.require(actor, institutionId, EducationPermission.VENDORS_MANAGE);
        try {
            Long id = jdbc.queryForObject(
                    "INSERT INTO manacommunity.education_vendors(institution_id,community_id,name,contact_name,phone,email,gst_number,address,created_by) VALUES (?,?,?,?,?,?,?,?,?) RETURNING id",
                    Long.class, institutionId, cid, requiredText(body, "name", 160), optionalText(body, "contactName", 120), optionalText(body, "phone", 30),
                    optionalText(body, "email", 180), optionalText(body, "gstNumber", 20), optionalText(body, "address", 300), access.user(actor));
            return access.one("SELECT * FROM manacommunity.education_vendors WHERE id=? AND community_id=?", id, cid);
        } catch (DuplicateKeyException dup) {
            throw bad("A vendor with this name already exists");
        }
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> vendors(UserPrincipal actor, long institutionId, boolean activeOnly) {
        long cid = scope(actor, institutionId, "PROCUREMENT");
        requireStaffMember(actor, institutionId);
        return jdbc.queryForList("SELECT * FROM manacommunity.education_vendors WHERE institution_id=? AND community_id=?" + (activeOnly ? " AND active=TRUE" : "") + " ORDER BY name", institutionId, cid);
    }

    @Transactional
    public Map<String, Object> setVendorActive(UserPrincipal actor, long institutionId, long vendorId, boolean active) {
        long cid = scope(actor, institutionId, "PROCUREMENT");
        access.require(actor, institutionId, EducationPermission.VENDORS_MANAGE);
        int n = jdbc.update("UPDATE manacommunity.education_vendors SET active=? WHERE id=? AND institution_id=? AND community_id=?", active, vendorId, institutionId, cid);
        if (n == 0) throw notFound("Vendor not found");
        return access.one("SELECT * FROM manacommunity.education_vendors WHERE id=? AND community_id=?", vendorId, cid);
    }

    // ================================================================== purchase requests

    @Transactional
    public Map<String, Object> createRequest(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long cid = scope(actor, institutionId, "PROCUREMENT");
        requireStaffMember(actor, institutionId);
        Long vendorId = optionalLong(body, "vendorId");
        if (vendorId != null) access.one("SELECT id FROM manacommunity.education_vendors WHERE id=? AND institution_id=? AND community_id=? AND active=TRUE", vendorId, institutionId, cid);
        List<Map<String, Object>> lines = lines(body);
        LocalDate needed = optionalDate(body, "neededBy");
        Long id = jdbc.queryForObject(
                "INSERT INTO manacommunity.education_purchase_requests(institution_id,community_id,request_no,title,vendor_id,needed_by,justification,requested_by) VALUES (?,?,?,?,?,?,?,?) RETURNING id",
                Long.class, institutionId, cid, "TMP-" + System.nanoTime(), requiredText(body, "title", 200), vendorId, needed == null ? null : Date.valueOf(needed),
                optionalText(body, "justification", 600), access.user(actor));
        jdbc.update("UPDATE manacommunity.education_purchase_requests SET request_no='PR-' || to_char(NOW(),'YYYY') || '-' || LPAD(id::text,5,'0') WHERE id=?", id);
        for (Map<String, Object> l : lines) {
            Long item = optionalLong(l, "inventoryItemId");
            if (item != null) access.one("SELECT id FROM manacommunity.education_campus_inventory WHERE id=? AND institution_id=? AND community_id=? AND active=TRUE", item, institutionId, cid);
            BigDecimal qty = requiredDecimal(l, "quantity");
            if (qty.signum() <= 0) throw bad("Line quantity must be positive");
            BigDecimal price = optionalDecimal(l, "unitPrice");
            if (price != null && price.signum() < 0) throw bad("unitPrice cannot be negative");
            jdbc.update("INSERT INTO manacommunity.education_purchase_request_lines(institution_id,community_id,request_id,inventory_item_id,description,quantity,unit_price) VALUES (?,?,?,?,?,?,?)",
                    institutionId, cid, id, item, requiredText(l, "description", 240), qty, price == null ? BigDecimal.ZERO : price);
        }
        recalcTotal(id);
        return requestDetail(id, cid);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> requests(UserPrincipal actor, long institutionId, String status) {
        long cid = scope(actor, institutionId, "PROCUREMENT");
        requireStaffMember(actor, institutionId);
        StringBuilder sql = new StringBuilder("SELECT r.*, v.name AS vendor_name, u.email AS requested_by_email FROM manacommunity.education_purchase_requests r "
                + "LEFT JOIN manacommunity.education_vendors v ON v.id=r.vendor_id JOIN manacommunity.app_user u ON u.id=r.requested_by WHERE r.institution_id=? AND r.community_id=?");
        List<Object> args = new ArrayList<>(List.of(institutionId, cid));
        if (!access.has(actor, institutionId, EducationPermission.PROCUREMENT_ORDER)) {
            sql.append(" AND r.requested_by=?");
            args.add(access.user(actor));
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND r.status=?");
            args.add(status.toUpperCase(Locale.ROOT));
        }
        sql.append(" ORDER BY r.created_at DESC LIMIT 300");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    @Transactional(readOnly = true)
    public Map<String, Object> request(UserPrincipal actor, long institutionId, long requestId) {
        long cid = scope(actor, institutionId, "PROCUREMENT");
        requireStaffMember(actor, institutionId);
        Map<String, Object> r = requestDetail(requestId, cid);
        if (!institutionMatches(r, institutionId)) throw notFound("Purchase request not found");
        if (((Number) r.get("requested_by")).longValue() != access.user(actor) && !access.has(actor, institutionId, EducationPermission.PROCUREMENT_ORDER)) throw forbidden("You can only view your own requests");
        return r;
    }

    @Transactional
    public Map<String, Object> submit(UserPrincipal actor, long institutionId, long requestId) {
        long cid = scope(actor, institutionId, "PROCUREMENT");
        Map<String, Object> r = lock(institutionId, cid, requestId);
        if (((Number) r.get("requested_by")).longValue() != access.user(actor)) throw forbidden("Only the requester can submit this request");
        if (!"DRAFT".equals(r.get("status"))) throw bad("Only a draft can be submitted");
        Integer lines = jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_purchase_request_lines WHERE request_id=?", Integer.class, requestId);
        if (lines == null || lines == 0) throw bad("Add at least one line before submitting");
        jdbc.update("UPDATE manacommunity.education_purchase_requests SET status='SUBMITTED',updated_at=NOW() WHERE id=? AND community_id=?", requestId, cid);
        for (Long adminId : access.administratorIds(institutionId, cid)) {
            if (adminId != access.user(actor)) {
                access.notifyUser(institutionId, cid, adminId, "PURCHASE_SUBMITTED", "Purchase request awaiting approval", r.get("request_no") + ": " + r.get("title"), "PURCHASE_REQUEST", requestId);
            }
        }
        return requestDetail(requestId, cid);
    }

    @Transactional
    public Map<String, Object> decide(UserPrincipal actor, long institutionId, long requestId, Map<String, Object> body) {
        long cid = scope(actor, institutionId, "PROCUREMENT");
        access.require(actor, institutionId, EducationPermission.PROCUREMENT_APPROVE);
        String decision = upper(body, "decision", "");
        if (!Set.of("APPROVED", "REJECTED").contains(decision)) throw bad("decision must be APPROVED or REJECTED");
        String note = optionalText(body, "note", 500);
        if ("REJECTED".equals(decision) && note == null) throw bad("A note is required when rejecting a request");
        Map<String, Object> r = lock(institutionId, cid, requestId);
        if (!"SUBMITTED".equals(r.get("status"))) throw bad("Only a submitted request can be decided");
        if (((Number) r.get("requested_by")).longValue() == access.user(actor) && !access.superAdmin(actor)) throw forbidden("A request cannot be approved by the person who raised it");
        jdbc.update("UPDATE manacommunity.education_purchase_requests SET status=?,decided_by=?,decided_at=NOW(),decision_note=?,updated_at=NOW() WHERE id=? AND community_id=?", decision, access.user(actor), note, requestId, cid);
        access.notifyUser(institutionId, cid, ((Number) r.get("requested_by")).longValue(), "PURCHASE_" + decision, "Purchase request " + decision.toLowerCase(Locale.ROOT),
                r.get("request_no") + (note == null ? "" : ": " + note), "PURCHASE_REQUEST", requestId);
        return requestDetail(requestId, cid);
    }

    @Transactional
    public Map<String, Object> markOrdered(UserPrincipal actor, long institutionId, long requestId, Map<String, Object> body) {
        long cid = scope(actor, institutionId, "PROCUREMENT");
        access.require(actor, institutionId, EducationPermission.PROCUREMENT_ORDER);
        Map<String, Object> r = lock(institutionId, cid, requestId);
        if (!"APPROVED".equals(r.get("status"))) throw bad("Only an approved request can be ordered");
        Long vendorId = optionalLong(body, "vendorId");
        if (vendorId == null) vendorId = r.get("vendor_id") == null ? null : ((Number) r.get("vendor_id")).longValue();
        if (vendorId == null) throw bad("A vendor is required to place the order");
        access.one("SELECT id FROM manacommunity.education_vendors WHERE id=? AND institution_id=? AND community_id=? AND active=TRUE", vendorId, institutionId, cid);
        jdbc.update("UPDATE manacommunity.education_purchase_requests SET status='ORDERED',vendor_id=?,ordered_at=NOW(),updated_at=NOW() WHERE id=? AND community_id=?", vendorId, requestId, cid);
        return requestDetail(requestId, cid);
    }

    /** Records goods received. Lines linked to an inventory item add a RECEIPT movement and raise stock. */
    @Transactional
    public Map<String, Object> receive(UserPrincipal actor, long institutionId, long requestId, Map<String, Object> body) {
        long cid = scope(actor, institutionId, "PROCUREMENT");
        access.require(actor, institutionId, EducationPermission.PROCUREMENT_RECEIVE);
        Map<String, Object> r = lock(institutionId, cid, requestId);
        if (!Set.of("ORDERED").contains(String.valueOf(r.get("status")))) throw bad("Goods can only be received against an ordered request");
        if (!(body.get("lines") instanceof List<?> items) || items.isEmpty()) throw bad("lines must list the received quantities");
        for (Object item : items) {
            if (!(item instanceof Map<?, ?> raw)) throw bad("Each received line must be an object");
            @SuppressWarnings("unchecked") Map<String, Object> l = (Map<String, Object>) raw;
            long lineId = requiredLong(l, "lineId");
            BigDecimal qty = requiredDecimal(l, "quantity");
            if (qty.signum() <= 0) throw bad("Received quantity must be positive");
            Map<String, Object> line = access.one("SELECT * FROM manacommunity.education_purchase_request_lines WHERE id=? AND request_id=? AND community_id=? FOR UPDATE", lineId, requestId, cid);
            BigDecimal remaining = ((BigDecimal) line.get("quantity")).subtract((BigDecimal) line.get("received_quantity"));
            if (qty.compareTo(remaining) > 0) throw bad("Received quantity exceeds what is still outstanding for line " + lineId);
            jdbc.update("UPDATE manacommunity.education_purchase_request_lines SET received_quantity=received_quantity+? WHERE id=?", qty, lineId);
            if (line.get("inventory_item_id") != null) {
                long itemId = ((Number) line.get("inventory_item_id")).longValue();
                access.one("SELECT id FROM manacommunity.education_campus_inventory WHERE id=? AND community_id=? FOR UPDATE", itemId, cid);
                jdbc.update("UPDATE manacommunity.education_campus_inventory SET quantity=quantity+? WHERE id=?", qty, itemId);
                jdbc.update("INSERT INTO manacommunity.education_inventory_movements(institution_id,community_id,item_id,movement_type,quantity,reference,notes,recorded_by) VALUES (?,?,?,'RECEIPT',?,?,?,?)",
                        institutionId, cid, itemId, qty, r.get("request_no"), "Purchase receipt", access.user(actor));
            }
        }
        Integer open = jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_purchase_request_lines WHERE request_id=? AND received_quantity<quantity", Integer.class, requestId);
        if (open != null && open == 0) {
            jdbc.update("UPDATE manacommunity.education_purchase_requests SET status='RECEIVED',received_at=NOW(),updated_at=NOW() WHERE id=? AND community_id=?", requestId, cid);
        }
        return requestDetail(requestId, cid);
    }

    @Transactional
    public Map<String, Object> cancel(UserPrincipal actor, long institutionId, long requestId) {
        long cid = scope(actor, institutionId, "PROCUREMENT");
        Map<String, Object> r = lock(institutionId, cid, requestId);
        boolean owner = ((Number) r.get("requested_by")).longValue() == access.user(actor);
        if (!owner) access.require(actor, institutionId, EducationPermission.PROCUREMENT_APPROVE);
        if (!Set.of("DRAFT", "SUBMITTED", "APPROVED").contains(String.valueOf(r.get("status")))) throw bad("An ordered or closed request cannot be cancelled");
        jdbc.update("UPDATE manacommunity.education_purchase_requests SET status='CANCELLED',updated_at=NOW() WHERE id=? AND community_id=?", requestId, cid);
        return requestDetail(requestId, cid);
    }

    // ================================================================== assets

    @Transactional
    public Map<String, Object> createAsset(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long cid = scope(actor, institutionId, "ASSETS");
        access.require(actor, institutionId, EducationPermission.ASSETS_MANAGE);
        Long vendorId = optionalLong(body, "vendorId");
        if (vendorId != null) access.one("SELECT id FROM manacommunity.education_vendors WHERE id=? AND institution_id=? AND community_id=?", vendorId, institutionId, cid);
        String status = upper(body, "status", "IN_USE");
        if (!ASSET_STATUS.contains(status)) throw bad("Invalid asset status");
        BigDecimal cost = optionalDecimal(body, "purchaseCost");
        if (cost != null && cost.signum() < 0) throw bad("purchaseCost cannot be negative");
        LocalDate purchase = optionalDate(body, "purchaseDate");
        LocalDate warranty = optionalDate(body, "warrantyUntil");
        try {
            Long id = jdbc.queryForObject(
                    "INSERT INTO manacommunity.education_assets(institution_id,community_id,branch_id,asset_tag,name,category,location,purchase_date,purchase_cost,vendor_id,warranty_until,status,assigned_to_user_id,created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?) RETURNING id",
                    Long.class, institutionId, cid, optionalLong(body, "branchId"), requiredText(body, "assetTag", 60).toUpperCase(Locale.ROOT), requiredText(body, "name", 180),
                    optionalText(body, "category", 100), optionalText(body, "location", 160), purchase == null ? null : Date.valueOf(purchase), cost, vendorId,
                    warranty == null ? null : Date.valueOf(warranty), status, optionalLong(body, "assignedToUserId"), access.user(actor));
            return access.one("SELECT * FROM manacommunity.education_assets WHERE id=? AND community_id=?", id, cid);
        } catch (DuplicateKeyException dup) {
            throw bad("An asset with this tag already exists");
        }
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> assets(UserPrincipal actor, long institutionId, String status) {
        long cid = scope(actor, institutionId, "ASSETS");
        requireStaffMember(actor, institutionId);
        StringBuilder sql = new StringBuilder("SELECT a.*, "
                + "(SELECT MIN(m.scheduled_on) FROM manacommunity.education_asset_maintenance m WHERE m.asset_id=a.id AND m.status='SCHEDULED') AS next_maintenance_on "
                + "FROM manacommunity.education_assets a WHERE a.institution_id=? AND a.community_id=?");
        List<Object> args = new ArrayList<>(List.of(institutionId, cid));
        if (status != null && !status.isBlank()) {
            sql.append(" AND a.status=?");
            args.add(status.toUpperCase(Locale.ROOT));
        }
        sql.append(" ORDER BY a.asset_tag LIMIT 500");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    @Transactional
    public Map<String, Object> updateAsset(UserPrincipal actor, long institutionId, long assetId, Map<String, Object> body) {
        long cid = scope(actor, institutionId, "ASSETS");
        access.require(actor, institutionId, EducationPermission.ASSETS_MANAGE);
        Map<String, Object> a = access.one("SELECT * FROM manacommunity.education_assets WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE", assetId, institutionId, cid);
        String status = body.get("status") == null ? String.valueOf(a.get("status")) : upper(body, "status", "");
        if (!ASSET_STATUS.contains(status)) throw bad("Invalid asset status");
        if ("RETIRED".equals(a.get("status")) && !"RETIRED".equals(status)) throw bad("A retired asset cannot be put back into service");
        String location = body.containsKey("location") ? optionalText(body, "location", 160) : (String) a.get("location");
        Long assignee = body.containsKey("assignedToUserId") ? optionalLong(body, "assignedToUserId") : (a.get("assigned_to_user_id") == null ? null : ((Number) a.get("assigned_to_user_id")).longValue());
        if ("RETIRED".equals(status)) assignee = null;
        jdbc.update("UPDATE manacommunity.education_assets SET status=?,location=?,assigned_to_user_id=?,updated_at=NOW() WHERE id=? AND community_id=?", status, location, assignee, assetId, cid);
        return access.one("SELECT * FROM manacommunity.education_assets WHERE id=? AND community_id=?", assetId, cid);
    }

    @Transactional
    public Map<String, Object> scheduleMaintenance(UserPrincipal actor, long institutionId, long assetId, Map<String, Object> body) {
        long cid = scope(actor, institutionId, "ASSETS");
        access.require(actor, institutionId, EducationPermission.ASSETS_MANAGE);
        Map<String, Object> a = access.one("SELECT status FROM manacommunity.education_assets WHERE id=? AND institution_id=? AND community_id=?", assetId, institutionId, cid);
        if ("RETIRED".equals(a.get("status"))) throw bad("A retired asset cannot be scheduled for maintenance");
        String kind = upper(body, "kind", "PREVENTIVE");
        if (!MAINT_KINDS.contains(kind)) throw bad("Invalid maintenance kind");
        LocalDate on = requiredDate(body, "scheduledOn");
        Long vendorId = optionalLong(body, "vendorId");
        if (vendorId != null) access.one("SELECT id FROM manacommunity.education_vendors WHERE id=? AND institution_id=? AND community_id=?", vendorId, institutionId, cid);
        Long id = jdbc.queryForObject(
                "INSERT INTO manacommunity.education_asset_maintenance(institution_id,community_id,asset_id,kind,scheduled_on,vendor_id,description,created_by) VALUES (?,?,?,?,?,?,?,?) RETURNING id",
                Long.class, institutionId, cid, assetId, kind, Date.valueOf(on), vendorId, optionalText(body, "description", 500), access.user(actor));
        if (Boolean.TRUE.equals(body.get("startNow"))) {
            jdbc.update("UPDATE manacommunity.education_assets SET status='UNDER_MAINTENANCE',updated_at=NOW() WHERE id=? AND community_id=?", assetId, cid);
        }
        return access.one("SELECT * FROM manacommunity.education_asset_maintenance WHERE id=? AND community_id=?", id, cid);
    }

    @Transactional
    public Map<String, Object> completeMaintenance(UserPrincipal actor, long institutionId, long maintenanceId, Map<String, Object> body) {
        long cid = scope(actor, institutionId, "ASSETS");
        access.require(actor, institutionId, EducationPermission.ASSETS_MANAGE);
        Map<String, Object> m = access.one("SELECT * FROM manacommunity.education_asset_maintenance WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE", maintenanceId, institutionId, cid);
        if (!"SCHEDULED".equals(m.get("status"))) throw bad("Only a scheduled maintenance can be completed");
        String outcome = upper(body, "status", "COMPLETED");
        if (!Set.of("COMPLETED", "CANCELLED").contains(outcome)) throw bad("status must be COMPLETED or CANCELLED");
        BigDecimal cost = optionalDecimal(body, "cost");
        if (cost != null && cost.signum() < 0) throw bad("cost cannot be negative");
        LocalDate done = optionalDate(body, "completedOn");
        if (done == null) done = LocalDate.now();
        jdbc.update("UPDATE manacommunity.education_asset_maintenance SET status=?,completed_on=?,cost=COALESCE(?,cost) WHERE id=? AND community_id=?",
                outcome, "COMPLETED".equals(outcome) ? Date.valueOf(done) : null, cost, maintenanceId, cid);
        Integer stillScheduled = jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_asset_maintenance WHERE asset_id=? AND status='SCHEDULED' AND scheduled_on<=CURRENT_DATE", Integer.class, m.get("asset_id"));
        if (stillScheduled == null || stillScheduled == 0) {
            jdbc.update("UPDATE manacommunity.education_assets SET status='IN_USE',updated_at=NOW() WHERE id=? AND community_id=? AND status='UNDER_MAINTENANCE'", m.get("asset_id"), cid);
        }
        return access.one("SELECT * FROM manacommunity.education_asset_maintenance WHERE id=? AND community_id=?", maintenanceId, cid);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> maintenance(UserPrincipal actor, long institutionId, Long assetId, boolean dueOnly) {
        long cid = scope(actor, institutionId, "ASSETS");
        requireStaffMember(actor, institutionId);
        StringBuilder sql = new StringBuilder("SELECT m.*, a.asset_tag, a.name AS asset_name FROM manacommunity.education_asset_maintenance m JOIN manacommunity.education_assets a ON a.id=m.asset_id WHERE m.institution_id=? AND m.community_id=?");
        List<Object> args = new ArrayList<>(List.of(institutionId, cid));
        if (assetId != null) {
            sql.append(" AND m.asset_id=?");
            args.add(assetId);
        }
        if (dueOnly) sql.append(" AND m.status='SCHEDULED' AND m.scheduled_on<=CURRENT_DATE + 14");
        sql.append(" ORDER BY m.scheduled_on LIMIT 300");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    // ------------------------------------------------------------------ helpers

    private Map<String, Object> lock(long institutionId, long cid, long requestId) {
        return access.one("SELECT * FROM manacommunity.education_purchase_requests WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE", requestId, institutionId, cid);
    }

    private boolean institutionMatches(Map<String, Object> r, long institutionId) {
        return ((Number) r.get("institution_id")).longValue() == institutionId;
    }

    private void recalcTotal(long requestId) {
        jdbc.update("UPDATE manacommunity.education_purchase_requests SET total_estimate=COALESCE((SELECT SUM(quantity*unit_price) FROM manacommunity.education_purchase_request_lines WHERE request_id=?),0) WHERE id=?", requestId, requestId);
    }

    private Map<String, Object> requestDetail(long id, long cid) {
        Map<String, Object> r = new LinkedHashMap<>(access.one(
                "SELECT r.*, v.name AS vendor_name FROM manacommunity.education_purchase_requests r LEFT JOIN manacommunity.education_vendors v ON v.id=r.vendor_id WHERE r.id=? AND r.community_id=?", id, cid));
        r.put("lines", jdbc.queryForList("SELECT * FROM manacommunity.education_purchase_request_lines WHERE request_id=? AND community_id=? ORDER BY id", id, cid));
        return r;
    }

    private static List<Map<String, Object>> lines(Map<String, Object> body) {
        if (!(body.get("lines") instanceof List<?> raw) || raw.isEmpty()) throw bad("At least one line is required");
        if (raw.size() > 100) throw bad("At most 100 lines per request");
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object o : raw) {
            if (!(o instanceof Map<?, ?> m)) throw bad("Each line must be an object");
            @SuppressWarnings("unchecked") Map<String, Object> line = (Map<String, Object>) m;
            out.add(line);
        }
        return out;
    }
}
