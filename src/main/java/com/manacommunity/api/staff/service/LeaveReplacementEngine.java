package com.manacommunity.api.staff.service;

import com.manacommunity.api.staff.entity.ReplacementOffer;
import com.manacommunity.api.staff.entity.Staff;
import com.manacommunity.api.staff.repository.ReplacementOfferRepository;
import com.manacommunity.api.staff.repository.StaffRepository;
import com.manacommunity.api.staff.enums.StaffCategory;
import com.manacommunity.api.staff.enums.StaffStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class LeaveReplacementEngine {

    private final StaffRepository staffRepository;
    private final ReplacementOfferRepository offerRepository;

    @Transactional
    public List<ReplacementOffer> initiateReplacement(Long leaveRequestId, Long absentStaffId,
                                                        Long communityId, StaffCategory category,
                                                        Long shiftDefinitionId, LocalDate shiftDate) {
        List<Staff> candidates = staffRepository.findActiveByCategory(communityId, category)
                .stream()
                .filter(s -> !s.getId().equals(absentStaffId))
                .filter(s -> s.getStatus() == StaffStatus.ACTIVE)
                .limit(3)
                .toList();

        return candidates.stream()
                .map(candidate -> {
                    ReplacementOffer offer = new ReplacementOffer();
                    offer.setLeaveRequestId(leaveRequestId);
                    offer.setAbsentStaffId(absentStaffId);
                    offer.setOfferedToStaffId(candidate.getId());
                    offer.setCommunityId(communityId);
                    offer.setShiftDate(shiftDate);
                    offer.setShiftDefinitionId(shiftDefinitionId);
                    offer.setStatus("PENDING");
                    offer.setOfferedAt(LocalDateTime.now());
                    return offerRepository.save(offer);
                })
                .toList();
    }

    @Transactional
    public void acceptOffer(Long offerId, Long staffId) {
        offerRepository.findById(offerId).ifPresent(offer -> {
            if (offer.getOfferedToStaffId().equals(staffId) && "PENDING".equals(offer.getStatus())) {
                offer.setStatus("ACCEPTED");
                offer.setRespondedAt(LocalDateTime.now());
                offerRepository.save(offer);
            }
        });
    }

    @Transactional
    public void declineOffer(Long offerId, Long staffId) {
        offerRepository.findById(offerId).ifPresent(offer -> {
            if (offer.getOfferedToStaffId().equals(staffId) && "PENDING".equals(offer.getStatus())) {
                offer.setStatus("DECLINED");
                offer.setRespondedAt(LocalDateTime.now());
                offerRepository.save(offer);
            }
        });
    }
}
