package com.manacommunity.api.education.service;

import com.manacommunity.api.education.security.EducationPermission;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.manacommunity.api.education.service.EducationAccessSupport.*;

/** Hostel roll call + mess menu, and transport maintenance, fuel logs and route allocation overview. */
@Service
@RequiredArgsConstructor
public class EducationHostelTransportService {
    private static final Set<String> SESSIONS = Set.of("MORNING", "EVENING", "NIGHT");
    private static final Set<String> ROLL_STATUS = Set.of("PRESENT", "ABSENT", "ON_LEAVE");
    private static final Set<String> MEALS = Set.of("BREAKFAST", "LUNCH", "SNACKS", "DINNER");
    private static final Set<String> MAINT_KINDS = Set.of("SERVICE", "REPAIR", "INSPECTION", "INSURANCE", "FITNESS", "TYRES", "OTHER");

    private final JdbcTemplate jdbc;
    private final EducationAccessSupport access;
    private final EducationModuleGateService gate;
    private final EducationDashboardService dashboard;

    // ================================================================== hostel

    /** Residents with any mark already recorded for the date and session; a resident on an approved out-pass is flagged. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> rollCallSheet(UserPrincipal actor, long institutionId, LocalDate date, String session) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, "HOSTEL_PLUS");
        access.require(actor, institutionId, EducationPermission.HOSTEL_MANAGE);
        String sess = checkSession(session);
        return jdbc.queryForList(
                "SELECT a.id AS allocation_id, a.student_id, s.admission_number, s.given_name, s.family_name, r.building, r.room_number, "
                        + "rc.status AS marked_status, rc.note AS marked_note, "
                        + "EXISTS (SELECT 1 FROM manacommunity.education_hostel_leaves l WHERE l.allocation_id=a.id AND l.status='CHECKED_OUT') AS on_leave "
                        + "FROM manacommunity.education_hostel_allocations a "
                        + "JOIN manacommunity.education_hostel_rooms r ON r.id=a.room_id "
                        + "JOIN manacommunity.education_students s ON s.id=a.student_id AND s.institution_id=a.institution_id AND s.community_id=a.community_id "
                        + "LEFT JOIN manacommunity.education_hostel_roll_calls rc ON rc.allocation_id=a.id AND rc.call_date=? AND rc.session=? "
                        + "WHERE a.institution_id=? AND a.community_id=? AND a.status='ACTIVE' ORDER BY r.building, r.room_number, s.admission_number",
                Date.valueOf(date == null ? LocalDate.now() : date), sess, institutionId, cid);
    }

    @Transactional
    public Map<String, Object> markRollCall(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, "HOSTEL_PLUS");
        access.require(actor, institutionId, EducationPermission.HOSTEL_MANAGE);
        LocalDate date = requiredDate(body, "callDate");
        if (date.isAfter(LocalDate.now())) throw bad("callDate cannot be in the future");
        String session = checkSession(upper(body, "session", ""));
        if (!(body.get("entries") instanceof List<?> entries) || entries.isEmpty()) throw bad("entries must contain at least one resident");
        if (entries.size() > 500) throw bad("At most 500 residents can be marked at once");
        int saved = 0;
        int absentNotified = 0;
        for (Object item : entries) {
            if (!(item instanceof Map<?, ?> raw)) throw bad("Each entry must be an object");
            @SuppressWarnings("unchecked") Map<String, Object> e = (Map<String, Object>) raw;
            long allocationId = requiredLong(e, "allocationId");
            String status = upper(e, "status", "");
            if (!ROLL_STATUS.contains(status)) throw bad("status must be PRESENT, ABSENT or ON_LEAVE");
            Map<String, Object> alloc = access.one("SELECT student_id FROM manacommunity.education_hostel_allocations WHERE id=? AND institution_id=? AND community_id=? AND status='ACTIVE'", allocationId, institutionId, cid);
            long studentId = ((Number) alloc.get("student_id")).longValue();
            List<Map<String, Object>> prev = jdbc.queryForList("SELECT status FROM manacommunity.education_hostel_roll_calls WHERE allocation_id=? AND call_date=? AND session=?", allocationId, Date.valueOf(date), session);
            jdbc.update("INSERT INTO manacommunity.education_hostel_roll_calls(institution_id,community_id,allocation_id,student_id,call_date,session,status,note,marked_by) VALUES (?,?,?,?,?,?,?,?,?) "
                            + "ON CONFLICT (allocation_id,call_date,session) DO UPDATE SET status=EXCLUDED.status,note=EXCLUDED.note,marked_by=EXCLUDED.marked_by,marked_at=NOW()",
                    institutionId, cid, allocationId, studentId, Date.valueOf(date), session, status, optionalText(e, "note", 300), access.user(actor));
            saved++;
            boolean wasAbsent = !prev.isEmpty() && "ABSENT".equals(prev.get(0).get("status"));
            if ("ABSENT".equals(status) && !wasAbsent) {
                dashboard.notifyParents(institutionId, cid, studentId, "HOSTEL_ABSENT", "Hostel roll call: absent",
                        "Your ward was marked absent at the " + session.toLowerCase() + " roll call on " + date + ".", "HOSTEL_ROLL_CALL", allocationId);
                absentNotified++;
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("saved", saved);
        out.put("absentNotified", absentNotified);
        return out;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> rollCallHistory(UserPrincipal actor, long institutionId, long studentId, LocalDate from) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, "HOSTEL_PLUS");
        if (!access.has(actor, institutionId, EducationPermission.HOSTEL_MANAGE) && !access.isGuardianOf(actor, institutionId, studentId)) {
            throw forbidden("Warden, administrator or guardian access is required");
        }
        return jdbc.queryForList(
                "SELECT call_date, session, status, note FROM manacommunity.education_hostel_roll_calls WHERE institution_id=? AND community_id=? AND student_id=? AND call_date>=? ORDER BY call_date DESC, session LIMIT 200",
                institutionId, cid, studentId, Date.valueOf(from == null ? LocalDate.now().minusDays(30) : from));
    }

    @Transactional
    public Map<String, Object> setMessMenu(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, "HOSTEL_PLUS");
        access.require(actor, institutionId, EducationPermission.HOSTEL_MANAGE);
        LocalDate date = requiredDate(body, "menuDate");
        String meal = upper(body, "meal", "");
        if (!MEALS.contains(meal)) throw bad("meal must be BREAKFAST, LUNCH, SNACKS or DINNER");
        jdbc.update("INSERT INTO manacommunity.education_hostel_mess_menu(institution_id,community_id,menu_date,meal,items,created_by) VALUES (?,?,?,?,?,?) "
                        + "ON CONFLICT (institution_id,menu_date,meal) DO UPDATE SET items=EXCLUDED.items,created_by=EXCLUDED.created_by",
                institutionId, cid, Date.valueOf(date), meal, requiredText(body, "items", 500), access.user(actor));
        return access.one("SELECT * FROM manacommunity.education_hostel_mess_menu WHERE institution_id=? AND community_id=? AND menu_date=? AND meal=?", institutionId, cid, Date.valueOf(date), meal);
    }

    /** Visible to institution members and to guardians of the institution. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> messMenu(UserPrincipal actor, long institutionId, LocalDate from, LocalDate to) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, "HOSTEL_PLUS");
        if (!access.superAdmin(actor) && access.roleOrNull(actor, institutionId) == null && !access.hasGuardianLink(institutionId, cid, access.user(actor))) {
            throw forbidden("Institution membership or guardian access is required");
        }
        LocalDate start = from == null ? LocalDate.now() : from;
        LocalDate end = to == null ? start.plusDays(6) : to;
        if (end.isBefore(start) || start.plusDays(62).isBefore(end)) throw bad("The date range must be between 0 and 62 days");
        return jdbc.queryForList(
                "SELECT menu_date, meal, items FROM manacommunity.education_hostel_mess_menu WHERE institution_id=? AND community_id=? AND menu_date BETWEEN ? AND ? ORDER BY menu_date, array_position(ARRAY['BREAKFAST','LUNCH','SNACKS','DINNER'], meal::text)",
                institutionId, cid, Date.valueOf(start), Date.valueOf(end));
    }

    // ================================================================== transport

    @Transactional(readOnly = true)
    public List<Map<String, Object>> vehicles(UserPrincipal actor, long institutionId) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, "TRANSPORT_PLUS");
        access.require(actor, institutionId, EducationPermission.TRANSPORT_MANAGE);
        return jdbc.queryForList(
                "SELECT v.id, v.registration_number, v.capacity, v.driver_name, v.driver_phone, r.name AS route_name FROM manacommunity.education_transport_vehicles v "
                        + "JOIN manacommunity.education_transport_routes r ON r.id=v.route_id WHERE v.institution_id=? AND v.community_id=? AND v.active=TRUE ORDER BY v.registration_number",
                institutionId, cid);
    }

    @Transactional
    public Map<String, Object> addMaintenance(UserPrincipal actor, long institutionId, long vehicleId, Map<String, Object> body) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, "TRANSPORT_PLUS");
        access.require(actor, institutionId, EducationPermission.TRANSPORT_MANAGE);
        vehicle(institutionId, cid, vehicleId);
        String kind = upper(body, "kind", "SERVICE");
        if (!MAINT_KINDS.contains(kind)) throw bad("Invalid maintenance kind");
        LocalDate service = requiredDate(body, "serviceDate");
        LocalDate next = optionalDate(body, "nextDueDate");
        if (next != null && next.isBefore(service)) throw bad("nextDueDate cannot be before serviceDate");
        BigDecimal cost = optionalDecimal(body, "cost");
        Long id = jdbc.queryForObject(
                "INSERT INTO manacommunity.education_transport_maintenance(institution_id,community_id,vehicle_id,service_date,kind,description,cost,odometer_km,vendor_name,next_due_date,recorded_by) VALUES (?,?,?,?,?,?,?,?,?,?,?) RETURNING id",
                Long.class, institutionId, cid, vehicleId, Date.valueOf(service), kind, optionalText(body, "description", 500), cost == null ? BigDecimal.ZERO : cost,
                optionalLong(body, "odometerKm"), optionalText(body, "vendorName", 160), next == null ? null : Date.valueOf(next), access.user(actor));
        return access.one("SELECT * FROM manacommunity.education_transport_maintenance WHERE id=? AND community_id=?", id, cid);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> maintenance(UserPrincipal actor, long institutionId, Long vehicleId) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, "TRANSPORT_PLUS");
        access.require(actor, institutionId, EducationPermission.TRANSPORT_MANAGE);
        StringBuilder sql = new StringBuilder("SELECT m.*, v.registration_number FROM manacommunity.education_transport_maintenance m JOIN manacommunity.education_transport_vehicles v ON v.id=m.vehicle_id WHERE m.institution_id=? AND m.community_id=?");
        List<Object> args = new ArrayList<>(List.of(institutionId, cid));
        if (vehicleId != null) {
            sql.append(" AND m.vehicle_id=?");
            args.add(vehicleId);
        }
        sql.append(" ORDER BY m.service_date DESC, m.id DESC LIMIT 300");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    /** Vehicles whose latest maintenance record of a kind has a next due date inside the window (or already past). */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> maintenanceDue(UserPrincipal actor, long institutionId, int withinDays) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, "TRANSPORT_PLUS");
        access.require(actor, institutionId, EducationPermission.TRANSPORT_MANAGE);
        int days = Math.max(0, Math.min(180, withinDays));
        return jdbc.queryForList(
                "SELECT * FROM (SELECT DISTINCT ON (m.vehicle_id, m.kind) m.vehicle_id, v.registration_number, m.kind, m.next_due_date, (m.next_due_date - CURRENT_DATE) AS days_left "
                        + "FROM manacommunity.education_transport_maintenance m JOIN manacommunity.education_transport_vehicles v ON v.id=m.vehicle_id "
                        + "WHERE m.institution_id=? AND m.community_id=? AND v.active=TRUE ORDER BY m.vehicle_id, m.kind, m.service_date DESC, m.id DESC) latest "
                        + "WHERE next_due_date IS NOT NULL AND next_due_date <= CURRENT_DATE + ? ORDER BY next_due_date",
                institutionId, cid, days);
    }

    @Transactional
    public Map<String, Object> addFuel(UserPrincipal actor, long institutionId, long vehicleId, Map<String, Object> body) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, "TRANSPORT_PLUS");
        access.require(actor, institutionId, EducationPermission.TRANSPORT_MANAGE);
        vehicle(institutionId, cid, vehicleId);
        LocalDate date = requiredDate(body, "fillDate");
        if (date.isAfter(LocalDate.now())) throw bad("fillDate cannot be in the future");
        BigDecimal liters = requiredDecimal(body, "liters");
        if (liters.signum() <= 0) throw bad("liters must be positive");
        BigDecimal amount = optionalDecimal(body, "amount");
        Long id = jdbc.queryForObject(
                "INSERT INTO manacommunity.education_transport_fuel_logs(institution_id,community_id,vehicle_id,fill_date,liters,amount,odometer_km,station,recorded_by) VALUES (?,?,?,?,?,?,?,?,?) RETURNING id",
                Long.class, institutionId, cid, vehicleId, Date.valueOf(date), liters, amount == null ? BigDecimal.ZERO : amount,
                optionalLong(body, "odometerKm"), optionalText(body, "station", 160), access.user(actor));
        return access.one("SELECT * FROM manacommunity.education_transport_fuel_logs WHERE id=? AND community_id=?", id, cid);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> fuelLogs(UserPrincipal actor, long institutionId, Long vehicleId) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, "TRANSPORT_PLUS");
        access.require(actor, institutionId, EducationPermission.TRANSPORT_MANAGE);
        StringBuilder sql = new StringBuilder("SELECT f.*, v.registration_number FROM manacommunity.education_transport_fuel_logs f JOIN manacommunity.education_transport_vehicles v ON v.id=f.vehicle_id WHERE f.institution_id=? AND f.community_id=?");
        List<Object> args = new ArrayList<>(List.of(institutionId, cid));
        if (vehicleId != null) {
            sql.append(" AND f.vehicle_id=?");
            args.add(vehicleId);
        }
        sql.append(" ORDER BY f.fill_date DESC, f.id DESC LIMIT 300");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    /** Per vehicle: litres, spend and mileage (full-tank method: distance between first and last odometer reading over litres bought after the first fill). */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> fuelSummary(UserPrincipal actor, long institutionId, LocalDate from, LocalDate to) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, "TRANSPORT_PLUS");
        access.require(actor, institutionId, EducationPermission.TRANSPORT_MANAGE);
        LocalDate end = to == null ? LocalDate.now() : to;
        LocalDate start = from == null ? end.minusDays(30) : from;
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT v.id AS vehicle_id, v.registration_number, COUNT(f.id) AS fills, COALESCE(SUM(f.liters),0) AS liters, COALESCE(SUM(f.amount),0) AS amount, "
                        + "MIN(f.odometer_km) AS first_km, MAX(f.odometer_km) AS last_km, SUM(f.liters) FILTER (WHERE f.odometer_km IS NOT NULL) AS odo_liters "
                        + "FROM manacommunity.education_transport_vehicles v LEFT JOIN manacommunity.education_transport_fuel_logs f ON f.vehicle_id=v.id AND f.fill_date BETWEEN ? AND ? "
                        + "WHERE v.institution_id=? AND v.community_id=? AND v.active=TRUE GROUP BY v.id, v.registration_number ORDER BY v.registration_number",
                Date.valueOf(start), Date.valueOf(end), institutionId, cid);
        Map<Long, BigDecimal> firstFill = new java.util.HashMap<>();
        jdbc.queryForList(
                "SELECT DISTINCT ON (vehicle_id) vehicle_id, liters FROM manacommunity.education_transport_fuel_logs WHERE institution_id=? AND community_id=? AND fill_date BETWEEN ? AND ? AND odometer_km IS NOT NULL ORDER BY vehicle_id, odometer_km",
                institutionId, cid, Date.valueOf(start), Date.valueOf(end))
                .forEach(r -> firstFill.put(((Number) r.get("vehicle_id")).longValue(), (BigDecimal) r.get("liters")));
        for (Map<String, Object> r : rows) {
            BigDecimal mileage = null;
            Number first = (Number) r.get("first_km");
            Number last = (Number) r.get("last_km");
            BigDecimal odoLiters = (BigDecimal) r.get("odo_liters");
            BigDecimal head = firstFill.get(((Number) r.get("vehicle_id")).longValue());
            if (first != null && last != null && odoLiters != null && head != null && last.longValue() > first.longValue()) {
                BigDecimal used = odoLiters.subtract(head);
                if (used.signum() > 0) mileage = BigDecimal.valueOf(last.longValue() - first.longValue()).divide(used, 2, java.math.RoundingMode.HALF_UP);
            }
            r.put("km_per_litre", mileage);
            r.remove("odo_liters");
        }
        return rows;
    }

    /** Route allocation map: capacity against allocated students, with the student count per stop. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> routeOverview(UserPrincipal actor, long institutionId) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, "TRANSPORT_PLUS");
        access.require(actor, institutionId, EducationPermission.TRANSPORT_MANAGE);
        List<Map<String, Object>> routes = jdbc.queryForList(
                "SELECT r.id, r.code, r.name, r.stops::text AS stops_json, "
                        + "COALESCE((SELECT SUM(v.capacity) FROM manacommunity.education_transport_vehicles v WHERE v.route_id=r.id AND v.active=TRUE),0) AS capacity, "
                        + "(SELECT COUNT(*) FROM manacommunity.education_transport_vehicles v WHERE v.route_id=r.id AND v.active=TRUE) AS vehicles, "
                        + "(SELECT COUNT(*) FROM manacommunity.education_transport_assignments a WHERE a.route_id=r.id AND a.status='ACTIVE') AS allocated "
                        + "FROM manacommunity.education_transport_routes r WHERE r.institution_id=? AND r.community_id=? AND r.active=TRUE ORDER BY r.name",
                institutionId, cid);
        for (Map<String, Object> r : routes) {
            long cap = ((Number) r.get("capacity")).longValue();
            long allocated = ((Number) r.get("allocated")).longValue();
            r.put("utilisation_percent", cap == 0 ? null : Math.round(allocated * 1000.0 / cap) / 10.0);
            r.put("over_capacity", cap > 0 && allocated > cap);
            r.put("stops", jdbc.queryForList(
                    "SELECT COALESCE(a.stop_name,'(no stop)') AS stop, COUNT(*) AS students FROM manacommunity.education_transport_assignments a "
                            + "WHERE a.route_id=? AND a.status='ACTIVE' GROUP BY COALESCE(a.stop_name,'(no stop)') ORDER BY students DESC, 1", ((Number) r.get("id")).longValue()));
            r.remove("stops_json");
        }
        return routes;
    }

    private void vehicle(long institutionId, long cid, long vehicleId) {
        access.one("SELECT id FROM manacommunity.education_transport_vehicles WHERE id=? AND institution_id=? AND community_id=?", vehicleId, institutionId, cid);
    }

    private static String checkSession(String session) {
        String s = session == null ? "" : session.toUpperCase(java.util.Locale.ROOT);
        if (!SESSIONS.contains(s)) throw bad("session must be MORNING, EVENING or NIGHT");
        return s;
    }

}
