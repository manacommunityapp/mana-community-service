package com.manacommunity.api.homeservice.service;

import com.manacommunity.api.homeservice.dto.HomeServiceAttendanceRequest;
import com.manacommunity.api.homeservice.dto.MonthlyBillCalculationResult;
import com.manacommunity.api.homeservice.model.entity.HomeServiceBookingEntity;
import com.manacommunity.api.homeservice.model.entity.HomeServiceAttendanceEntity;
import com.manacommunity.api.homeservice.model.enums.HomeServiceAttendanceStatus;
import com.manacommunity.api.homeservice.repository.HomeServiceBookingRepository;
import com.manacommunity.api.homeservice.repository.HomeServiceAttendanceRepository;
import com.manacommunity.api.homeservice.repository.HomeServiceWorkerRepository;
import com.manacommunity.api.config.tenant.TenantContext;
import com.manacommunity.api.user.model.AppUser;
import org.springframework.security.access.AccessDeniedException;
import com.manacommunity.api.homeservice.exception.HomeServiceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service("homeServiceAttendanceAndBillingService")
@RequiredArgsConstructor
public class HomeServiceAttendanceAndBillingService {
    private final HomeServiceAttendanceRepository attendanceRepository;
    private final HomeServiceBookingRepository bookingRepository;
    private final HomeServiceWorkerRepository workerRepository;

    @Transactional
    public HomeServiceAttendanceEntity markAttendance(HomeServiceAttendanceRequest req, AppUser actor) {
        HomeServiceBookingEntity booking = requireBooking(req.getBookingId());
        boolean resident = String.valueOf(actor.getId()).equals(booking.getResidentUserId());
        var worker = workerRepository.findById(booking.getWorkerId()).orElse(null);
        boolean assignedWorker = worker != null && String.valueOf(actor.getId()).equals(worker.getUserId())
                && booking.getCommunityId().equals(worker.getCommunityId());
        if (!resident && !assignedWorker && !isAdministrator(actor)) throw new AccessDeniedException("Only the booking resident, assigned worker, or a community administrator can mark attendance.");
        HomeServiceAttendanceEntity att = HomeServiceAttendanceEntity.builder()
                .id(UUID.randomUUID().toString())
                .bookingId(booking.getId())
                .workerId(booking.getWorkerId())
                .residentUserId(booking.getResidentUserId())
                .serviceDate(req.getServiceDate() != null ? req.getServiceDate() : LocalDate.now())
                .status(req.getStatus() != null ? req.getStatus() : HomeServiceAttendanceStatus.COMPLETED)
                .inTime(req.getInTime())
                .outTime(req.getOutTime())
                .markedBy(isAdministrator(actor) ? com.manacommunity.api.homeservice.model.enums.HomeServiceMarkedBy.ADMIN
                        : assignedWorker ? com.manacommunity.api.homeservice.model.enums.HomeServiceMarkedBy.WORKER
                        : com.manacommunity.api.homeservice.model.enums.HomeServiceMarkedBy.RESIDENT)
                .notes(req.getNotes())
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
        return attendanceRepository.save(att);
    }

    public List<HomeServiceAttendanceEntity> getAttendanceHistory(String bookingId, AppUser actor) {
        requireParticipant(bookingId, actor);
        return attendanceRepository.findByBookingIdOrderByServiceDateDesc(bookingId);
    }

    public MonthlyBillCalculationResult calculateMonthlyBill(String bookingId, LocalDate fromDate, LocalDate toDate, AppUser actor) {
        HomeServiceBookingEntity booking = requireParticipant(bookingId, actor);
        if (fromDate == null || toDate == null || fromDate.isAfter(toDate)) throw new IllegalArgumentException("A valid billing date range is required.");

        List<HomeServiceAttendanceEntity> logs = attendanceRepository.findByBookingIdAndServiceDateBetween(bookingId, fromDate, toDate);

        int completed = 0;
        int absent = 0;
        int leave = 0;

        for (HomeServiceAttendanceEntity log : logs) {
            if (log.getStatus() == HomeServiceAttendanceStatus.COMPLETED) completed++;
            else if (log.getStatus() == HomeServiceAttendanceStatus.ABSENT) absent++;
            else if (log.getStatus() == HomeServiceAttendanceStatus.LEAVE) leave++;
        }

        BigDecimal basePrice = booking.getPrice();
        BigDecimal totalBill = BigDecimal.ZERO;
        String formula = "";

        switch (booking.getPricingModel()) {
            case FIXED_MONTHLY:
                totalBill = basePrice;
                formula = "Fixed monthly rate applied.";
                break;
            case PER_DAY:
            case PER_VISIT:
                totalBill = basePrice.multiply(BigDecimal.valueOf(completed));
                formula = completed + " completed days × ₹" + basePrice + "/day";
                break;
            case PER_HOUR:
                totalBill = basePrice.multiply(BigDecimal.valueOf(completed));
                formula = completed + " hours × ₹" + basePrice + "/hr";
                break;
        }

        return MonthlyBillCalculationResult.builder()
                .totalScheduledDays(logs.size())
                .completedDays(completed)
                .absentDays(absent)
                .leaveDays(leave)
                .basePrice(basePrice)
                .totalBill(totalBill)
                .pricingModel(booking.getPricingModel().name())
                .formulaSummary(formula)
                .build();
    }

    private HomeServiceBookingEntity requireParticipant(String bookingId, AppUser actor) {
        HomeServiceBookingEntity booking = requireBooking(bookingId);
        boolean resident = String.valueOf(actor.getId()).equals(booking.getResidentUserId());
        var worker = workerRepository.findById(booking.getWorkerId()).orElse(null);
        boolean assignedWorker = worker != null && String.valueOf(actor.getId()).equals(worker.getUserId())
                && booking.getCommunityId().equals(worker.getCommunityId());
        if (!resident && !assignedWorker && !isAdministrator(actor)) throw new AccessDeniedException("You cannot access this booking's attendance or billing records.");
        return booking;
    }

    private HomeServiceBookingEntity requireBooking(String bookingId) {
        Long activeCommunityId = TenantContext.requireCommunityId();
        HomeServiceBookingEntity booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new HomeServiceNotFoundException("Booking not found: " + bookingId));
        if (!String.valueOf(activeCommunityId).equals(booking.getCommunityId())) throw new AccessDeniedException("Booking is outside the active community.");
        return booking;
    }

    private boolean isAdministrator(AppUser actor) {
        String role = actor.getRole() == null ? "" : actor.getRole().replace("ROLE_", "").toUpperCase();
        return role.equals("ADMIN") || role.equals("COMMUNITY_ADMIN") || role.equals("SUPER_ADMIN");
    }
}
