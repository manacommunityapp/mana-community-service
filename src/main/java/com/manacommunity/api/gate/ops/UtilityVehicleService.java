package com.manacommunity.api.gate.ops;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.security.CommunityStaff;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The gate's record of tankers, diesel, garbage and other service vehicles. */
@Service
@RequiredArgsConstructor
public class UtilityVehicleService {

    public static final Set<String> TYPES = Set.of("WATER_TANKER", "DIESEL_SUPPLY", "GARBAGE", "SEPTIC", "GAS", "OTHER");
    private static final int LONGEST_RANGE_DAYS = 366;

    private final UtilityVehicleEntryRepository entries;

    public record EntryRequest(String vehicleType, String vehicleNumber, String driverName, String driverPhone,
                               String supplier, BigDecimal quantity, String unit, String notes, String gate) {
    }

    public record TypeTotal(String vehicleType, long visits, BigDecimal quantity) {
    }

    @Transactional
    public UtilityVehicleEntry logEntry(AppUser staff, EntryRequest request, LocalDateTime now) {
        CommunityStaff.require(staff);
        Long communityId = CommunityStaff.communityOf(staff);
        String type = request.vehicleType() == null ? "" : request.vehicleType().trim().toUpperCase();
        if (!TYPES.contains(type)) {
            throw new InvalidInputException("Vehicle type must be one of " + String.join(", ", new java.util.TreeSet<>(TYPES)) + ".");
        }
        String plate = MaterialGatePassService.normalisePlate(request.vehicleNumber());
        if (plate == null) {
            throw new InvalidInputException("The vehicle number is required.");
        }
        if (request.quantity() != null && request.quantity().signum() < 0) {
            throw new InvalidInputException("The quantity cannot be negative.");
        }
        if (entries.existsByCommunityIdAndVehicleNumberAndExitedAtIsNull(communityId, plate)) {
            throw new InvalidInputException("This vehicle is already inside. Record its exit first.");
        }
        return entries.save(UtilityVehicleEntry.builder()
                .communityId(communityId).vehicleType(type).vehicleNumber(plate)
                .driverName(blank(request.driverName())).driverPhone(blank(request.driverPhone()))
                .supplier(blank(request.supplier())).quantity(request.quantity()).unit(blank(request.unit()))
                .notes(blank(request.notes())).gate(blank(request.gate()))
                .enteredAt(now).loggedBy(staff.getFullName()).build());
    }

    @Transactional
    public UtilityVehicleEntry logExit(AppUser staff, Long id, LocalDateTime now) {
        CommunityStaff.require(staff);
        Long communityId = CommunityStaff.communityOf(staff);
        UtilityVehicleEntry entry = entries.findById(id)
                .filter(e -> communityId.equals(e.getCommunityId()))
                .orElseThrow(() -> new ResourceNotFoundException("UtilityVehicleEntry", id));
        if (entry.getExitedAt() != null) {
            throw new InvalidInputException("This vehicle has already left.");
        }
        entry.setExitedAt(now);
        entry.setExitLoggedBy(staff.getFullName());
        return entries.save(entry);
    }

    @Transactional(readOnly = true)
    public List<UtilityVehicleEntry> inside(AppUser staff) {
        CommunityStaff.require(staff);
        return entries.findByCommunityIdAndExitedAtIsNullOrderByEnteredAtDesc(CommunityStaff.communityOf(staff));
    }

    @Transactional(readOnly = true)
    public List<UtilityVehicleEntry> between(AppUser staff, LocalDate from, LocalDate to) {
        CommunityStaff.require(staff);
        LocalDate end = to != null ? to : LocalDate.now();
        LocalDate start = from != null ? from : end;
        if (start.isAfter(end) || start.plusDays(LONGEST_RANGE_DAYS).isBefore(end)) {
            throw new InvalidInputException("Choose a date range of up to a year, start before end.");
        }
        return entries.findByCommunityIdAndEnteredAtBetweenOrderByEnteredAtDesc(
                CommunityStaff.communityOf(staff), start.atStartOfDay(), end.plusDays(1).atStartOfDay());
    }

    public static List<TypeTotal> totals(List<UtilityVehicleEntry> list) {
        Map<String, long[]> visits = new LinkedHashMap<>();
        Map<String, BigDecimal> quantity = new LinkedHashMap<>();
        for (UtilityVehicleEntry e : list) {
            visits.computeIfAbsent(e.getVehicleType(), k -> new long[1])[0]++;
            quantity.merge(e.getVehicleType(), e.getQuantity() == null ? BigDecimal.ZERO : e.getQuantity(), BigDecimal::add);
        }
        List<TypeTotal> rows = new ArrayList<>();
        visits.forEach((type, v) -> rows.add(new TypeTotal(type, v[0], quantity.get(type))));
        rows.sort(Comparator.comparing(TypeTotal::vehicleType));
        return rows;
    }

    private static String blank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
