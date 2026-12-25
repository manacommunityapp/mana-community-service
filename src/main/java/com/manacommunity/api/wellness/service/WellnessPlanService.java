package com.manacommunity.api.wellness.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.wellness.dto.DailyNutritionSummaryDto;
import com.manacommunity.api.wellness.entity.WellnessAppointment;
import com.manacommunity.api.wellness.entity.WellnessProfile;
import com.manacommunity.api.wellness.entity.WellnessProvider;
import com.manacommunity.api.notification.resident.ResidentNoticeRequested;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.wellness.repository.AccountabilityPartnerRepository;
import com.manacommunity.api.wellness.repository.WellnessAppointmentRepository;
import com.manacommunity.api.wellness.repository.WellnessProfileRepository;
import com.manacommunity.api.wellness.repository.WellnessProviderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Wellness goals, the weekly trend and booking a wellness provider. Goals come from the member's
 * profile targets; the weekly trend is built from the existing daily summaries.
 */
@Service
@RequiredArgsConstructor
public class WellnessPlanService {

    static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    /** Bookable hours (24h) until providers can set their own hours. */
    static final List<String> HOURS = List.of("09:00", "10:00", "11:00", "12:00", "14:00", "15:00", "16:00", "17:00", "18:00");

    private final WellnessProfileRepository profileRepo;
    private final WellnessProviderRepository providerRepo;
    private final WellnessAppointmentRepository appointmentRepo;
    private final WellnessService wellnessService;
    private final AccountabilityPartnerRepository partnerRepo;
    private final AppUserRepository userRepo;
    private final ApplicationEventPublisher events;

    public record Goals(LocalDate effectiveDate, int calorieTarget, int proteinTarget, int carbsTarget, int fatTarget, int waterTarget) {}

    public record WeeklyTrend(LocalDate weekStart, int avgCalories, double avgProtein, double avgCarbs, double avgFat,
                              int avgWater, int daysLogged, LocalDate bestDay, int streakDays) {}

    public record Slot(String time, String label, boolean available) {}

    public record BookingRequest(Long providerId, String date, String timeSlot, String sessionMode) {}

    /**
     * A request, not a confirmed appointment: providers have no login here, so the society office passes it on.
     * When {@code officeTold} is false nobody has seen it, and the member must phone the provider.
     */
    public record Booking(Long id, Long providerId, String providerName, LocalDate date, String timeSlot,
                          String sessionMode, BigDecimal fee, String status, String bookingRef,
                          String providerPhone, boolean officeTold) {}

    /** Only the partner's name is shared; their phone stays private. */
    public record Partner(Long id, Long memberId, String partnerName, String partnerContact, String consentStatus,
                          List<String> sharedMetrics, String status, LocalDate createdAt) {}

    @Transactional(readOnly = true)
    public List<Partner> partners(Long userId) {
        return partnerRepo.findByUserIdAndActiveTrue(userId).stream().map(p -> new Partner(
                p.getId(), p.getUserId(),
                userRepo.findById(p.getPartnerUserId()).map(u -> u.getName()).orElse("Partner"),
                "",
                p.getConsentStatus() == null ? "PENDING" : p.getConsentStatus().name(),
                p.getConsentType() == null ? List.of() : List.of(p.getConsentType().name()),
                "ACTIVE", p.getStartedDate())).toList();
    }

    @Transactional(readOnly = true)
    public Goals goals(Long userId) {
        Optional<WellnessProfile> p = profileRepo.findByUserId(userId);
        return new Goals(LocalDate.now(IST),
                p.map(WellnessProfile::getDailyCalorieTarget).filter(Objects::nonNull).orElse(2000),
                p.map(WellnessProfile::getDailyProteinTarget).filter(Objects::nonNull).orElse(60),
                p.map(WellnessProfile::getDailyCarbsTarget).filter(Objects::nonNull).orElse(250),
                p.map(WellnessProfile::getDailyFatTarget).filter(Objects::nonNull).orElse(65),
                p.map(WellnessProfile::getDailyWaterTargetMl).filter(Objects::nonNull).orElse(2500));
    }

    @Transactional(readOnly = true)
    public WeeklyTrend weekly(Long userId) {
        LocalDate today = LocalDate.now(IST);
        LocalDate start = today.minusDays(6);
        List<DailyNutritionSummaryDto> days = new ArrayList<>();
        for (LocalDate d = start; !d.isAfter(today); d = d.plusDays(1)) days.add(wellnessService.getDailySummary(userId, d));
        List<DailyNutritionSummaryDto> logged = days.stream().filter(d -> n(d.getMealCount()) > 0).toList();
        int count = logged.size();
        Goals g = goals(userId);
        LocalDate best = logged.stream()
                .min(Comparator.comparingInt(d -> Math.abs(n(d.getTotalCalories()) - g.calorieTarget())))
                .map(DailyNutritionSummaryDto::getDate).orElse(null);
        int streak = 0;
        for (int i = days.size() - 1; i >= 0 && n(days.get(i).getMealCount()) > 0; i--) streak++;
        return new WeeklyTrend(start,
                count == 0 ? 0 : (int) Math.round(logged.stream().mapToInt(d -> n(d.getTotalCalories())).average().orElse(0)),
                avg(logged, d -> d.getTotalProtein()), avg(logged, d -> d.getTotalCarbs()), avg(logged, d -> d.getTotalFat()),
                (int) Math.round(days.stream().mapToInt(d -> n(d.getTotalWaterMl())).average().orElse(0)),
                count, best, streak);
    }

    private static int n(Integer v) { return v == null ? 0 : v; }

    private static double avg(List<DailyNutritionSummaryDto> days, java.util.function.Function<DailyNutritionSummaryDto, BigDecimal> f) {
        if (days.isEmpty()) return 0;
        BigDecimal sum = days.stream().map(f).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(days.size()), 1, RoundingMode.HALF_UP).doubleValue();
    }

    private WellnessProvider provider(Long providerId, Long communityId) {
        WellnessProvider p = providerRepo.findById(providerId)
                .orElseThrow(() -> new ResourceNotFoundException("Wellness provider", providerId));
        boolean visible = Boolean.TRUE.equals(p.getActive())
                && (p.getCommunityId() == null || Objects.equals(p.getCommunityId(), communityId));
        if (!visible) throw new ResourceNotFoundException("Wellness provider", providerId);
        return p;
    }

    @Transactional(readOnly = true)
    public List<Slot> slots(Long providerId, LocalDate date, Long communityId) {
        provider(providerId, communityId);
        Set<String> taken = new HashSet<>();
        appointmentRepo.findByProviderIdAndApptDateAndStatusNot(providerId, date, "CANCELLED").forEach(a -> taken.add(a.getTimeSlot()));
        LocalDateTime now = LocalDateTime.now(IST);
        return HOURS.stream().map(h -> {
            LocalTime t = LocalTime.parse(h);
            boolean past = !LocalDateTime.of(date, t).isAfter(now);
            return new Slot(h, t.format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)), !past && !taken.contains(h));
        }).toList();
    }

    @Transactional
    public Booking book(Long userId, Long communityId, BookingRequest req) {
        if (req == null || req.providerId() == null) throw new IllegalArgumentException("Choose a provider.");
        WellnessProvider p = provider(req.providerId(), communityId);
        LocalDate date;
        try { date = LocalDate.parse(req.date()); } catch (Exception e) { throw new IllegalArgumentException("Choose a valid date."); }
        String slot = req.timeSlot() == null ? "" : req.timeSlot().trim();
        if (!HOURS.contains(slot)) throw new IllegalArgumentException("Choose one of the offered times.");
        if (!LocalDateTime.of(date, LocalTime.parse(slot)).isAfter(LocalDateTime.now(IST))) {
            throw new IllegalArgumentException("That time has already passed.");
        }
        String mode = req.sessionMode() == null ? "" : req.sessionMode().trim().toUpperCase(Locale.ROOT);
        if (!("ONLINE".equals(mode) && Boolean.TRUE.equals(p.getAvailableOnline()))
                && !("IN_PERSON".equals(mode) && Boolean.TRUE.equals(p.getAvailableInPerson()))) {
            throw new IllegalArgumentException("This provider does not offer that kind of session.");
        }
        boolean taken = appointmentRepo.findByProviderIdAndApptDateAndStatusNot(p.getId(), date, "CANCELLED").stream()
                .anyMatch(a -> a.getTimeSlot().equals(slot));
        if (taken) throw new IllegalStateException("That time was just booked. Please pick another.");
        WellnessAppointment a = WellnessAppointment.builder()
                .providerId(p.getId()).userId(userId).communityId(communityId)
                .apptDate(date).timeSlot(slot).sessionMode(mode).fee(p.getConsultationFee()).status("REQUESTED")
                .bookingRef("WEL-" + Long.toString(System.currentTimeMillis(), 36).toUpperCase(Locale.ROOT))
                .build();
        try {
            a = appointmentRepo.saveAndFlush(a);
        } catch (DataIntegrityViolationException e) {
            throw new IllegalStateException("That time was just booked. Please pick another.");
        }
        return new Booking(a.getId(), p.getId(), p.getName(), a.getApptDate(), a.getTimeSlot(), a.getSessionMode(),
                a.getFee(), a.getStatus(), a.getBookingRef(), p.getPhone(), tellOffice(userId, communityId, p, a));
    }

    private boolean tellOffice(Long userId, Long communityId, WellnessProvider p, WellnessAppointment a) {
        if (communityId == null) return false;
        List<Long> admins = Stream.of("ADMIN", "COMMUNITY_ADMIN")
                .flatMap(role -> userRepo.findByCommunityIdAndUserRoleName(communityId, role).stream())
                .filter(u -> !Boolean.FALSE.equals(u.getIsActive()))
                .map(AppUser::getId).distinct().toList();
        String from = userRepo.findById(userId).map(u -> Stream.of(u.getName(), u.getBlock(), u.getFlatNo(), u.getPhone())
                .filter(part -> part != null && !part.isBlank()).collect(Collectors.joining(", "))).orElse("A member");
        String message = "From " + from + ". Wants " + p.getName() + (p.getPhone() == null ? "" : " (" + p.getPhone() + ")")
                + " on " + a.getApptDate().format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)) + " at " + a.getTimeSlot()
                + ", " + ("ONLINE".equals(a.getSessionMode()) ? "online" : "in person") + ". Please confirm with both of them.";
        admins.forEach(id -> events.publishEvent(new ResidentNoticeRequested(
                id, communityId, "Wellness appointment request", message, "/notifications")));
        return !admins.isEmpty();
    }
}
