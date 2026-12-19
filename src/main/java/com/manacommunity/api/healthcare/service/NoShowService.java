package com.manacommunity.api.healthcare.service;

import com.manacommunity.api.healthcare.entity.AppointmentNoShow;
import com.manacommunity.api.healthcare.repository.AppointmentNoShowRepository;
import lombok.RequiredArgsConstructor;
import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.exception.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Service
@RequiredArgsConstructor
public class NoShowService {

    private final AppointmentNoShowRepository repo;

    @Transactional
    public AppointmentNoShow recordNoShow(Long communityId, Long appointmentId, Long doctorId,
                                          Long patientUserId, BigDecimal feeCharged) {
        AppointmentNoShow ns = new AppointmentNoShow();
        ns.setCommunityId(communityId);
        ns.setAppointmentId(appointmentId);
        ns.setDoctorId(doctorId);
        ns.setPatientUserId(patientUserId);
        ns.setNoShowAt(Instant.now());
        ns.setFeeCharged(feeCharged);
        return repo.save(ns);
    }

    @Transactional
    public AppointmentNoShow waiveFee(Long id, Long reviewedBy, String reason) {
        AppointmentNoShow ns = ownSociety(id);
        ns.setFeeWaived(true);
        ns.setWaiverReason(reason);
        ns.setReviewedBy(reviewedBy);
        return repo.save(ns);
    }

    @Transactional
    public AppointmentNoShow confirmNoShow(Long id, Long reviewedBy, BigDecimal fee) {
        AppointmentNoShow ns = ownSociety(id);
        ns.setFeeWaived(false);
        if (fee != null) {
            ns.setFeeCharged(fee);
        }
        ns.setReviewedBy(reviewedBy);
        return repo.save(ns);
    }

    private AppointmentNoShow ownSociety(Long id) {
        AppointmentNoShow ns = repo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("No-show not found"));
        AccessRules.requireCallersSociety(ns.getCommunityId(), "No-show");
        return ns;
    }

    public List<AppointmentNoShow> getByCommunity(Long communityId) {
        return repo.findByCommunityIdOrderByNoShowAtDesc(communityId);
    }

    public int countByPatient(Long communityId, Long patientUserId) {
        return repo.countByCommunityIdAndPatientUserId(communityId, patientUserId);
    }
}
