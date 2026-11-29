package com.manacommunity.api.staff.termination.service;

import com.manacommunity.api.staff.entity.Staff;
import com.manacommunity.api.staff.enums.StaffStatus;
import com.manacommunity.api.staff.repository.CheckpointQrTokenRepository;
import com.manacommunity.api.staff.repository.StaffRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class AccessRevocationService {

    private final StaffRepository staffRepository;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public void revokeAccess(Long staffId) {
        staffRepository.findById(staffId).ifPresent(staff -> {
            staff.setStatus(StaffStatus.TERMINATED);
            staffRepository.save(staff);
            eventPublisher.publishEvent(new StaffTerminatedEvent(this, staffId, staff.getCommunityId()));
            log.info("Access revoked for staff {}", staffId);
        });
    }

    public static class StaffTerminatedEvent extends org.springframework.context.ApplicationEvent {
        public final Long staffId;
        public final Long communityId;
        public StaffTerminatedEvent(Object source, Long staffId, Long communityId) {
            super(source);
            this.staffId = staffId;
            this.communityId = communityId;
        }
    }
}
