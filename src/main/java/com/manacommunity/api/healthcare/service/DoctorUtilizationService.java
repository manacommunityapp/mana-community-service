package com.manacommunity.api.healthcare.service;

import com.manacommunity.api.healthcare.entity.DoctorSlotUtilization;
import com.manacommunity.api.healthcare.repository.DoctorSlotUtilizationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@Service
@RequiredArgsConstructor
public class DoctorUtilizationService {

    private final DoctorSlotUtilizationRepository repo;

    @Transactional
    public DoctorSlotUtilization upsert(Long communityId, Long doctorId, LocalDate slotDate,
                                         int totalSlots, int bookedSlots, int attendedSlots,
                                         int noShowSlots, int cancelledSlots) {
        DoctorSlotUtilization u = repo
                .findByCommunityIdAndDoctorIdAndSlotDate(communityId, doctorId, slotDate)
                .orElseGet(() -> {
                    DoctorSlotUtilization n = new DoctorSlotUtilization();
                    n.setCommunityId(communityId);
                    n.setDoctorId(doctorId);
                    n.setSlotDate(slotDate);
                    return n;
                });
        u.setTotalSlots(totalSlots);
        u.setBookedSlots(bookedSlots);
        u.setAttendedSlots(attendedSlots);
        u.setNoShowSlots(noShowSlots);
        u.setCancelledSlots(cancelledSlots);
        u.setCalculatedAt(Instant.now());
        return repo.save(u);
    }

    public List<DoctorSlotUtilization> getForDoctor(Long communityId, Long doctorId, LocalDate from, LocalDate to) {
        return repo.findByCommunityIdAndDoctorIdAndSlotDateBetweenOrderBySlotDateAsc(communityId, doctorId, from, to);
    }

    public List<DoctorSlotUtilization> getForDate(Long communityId, LocalDate date) {
        return repo.findByCommunityIdAndSlotDateOrderByDoctorIdAsc(communityId, date);
    }

    public java.util.Map<String, Object> getSummary(Long communityId, LocalDate from, LocalDate to) {
        LocalDate effectiveFrom = from != null ? from : LocalDate.now().minusDays(30);
        LocalDate effectiveTo = to != null ? to : LocalDate.now();
        List<DoctorSlotUtilization> rows = repo.findByCommunityIdAndSlotDateBetweenOrderBySlotDateAsc(
                communityId, effectiveFrom, effectiveTo);
        int totalSlots = 0;
        int bookedSlots = 0;
        int attendedSlots = 0;
        int noShowSlots = 0;
        int cancelledSlots = 0;
        for (DoctorSlotUtilization u : rows) {
            totalSlots += u.getTotalSlots() != null ? u.getTotalSlots() : 0;
            bookedSlots += u.getBookedSlots() != null ? u.getBookedSlots() : 0;
            attendedSlots += u.getAttendedSlots() != null ? u.getAttendedSlots() : 0;
            noShowSlots += u.getNoShowSlots() != null ? u.getNoShowSlots() : 0;
            cancelledSlots += u.getCancelledSlots() != null ? u.getCancelledSlots() : 0;
        }
        double utilizationPct = totalSlots > 0 ? Math.round((bookedSlots * 1000.0) / totalSlots) / 10.0 : 0.0;
        java.util.Map<String, Object> summary = new java.util.LinkedHashMap<>();
        summary.put("totalSlots", totalSlots);
        summary.put("bookedSlots", bookedSlots);
        summary.put("attendedSlots", attendedSlots);
        summary.put("noShowSlots", noShowSlots);
        summary.put("cancelledSlots", cancelledSlots);
        summary.put("utilizationPct", utilizationPct);
        summary.put("byWeek", rows);
        return summary;
    }
}
