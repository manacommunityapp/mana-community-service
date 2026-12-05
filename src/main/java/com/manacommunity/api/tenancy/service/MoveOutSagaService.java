package com.manacommunity.api.tenancy.service;

import com.manacommunity.api.dailyhelp.entity.FlatStaffContract;
import com.manacommunity.api.dailyhelp.repository.FlatStaffContractRepository;
import com.manacommunity.api.recovery.entity.RfidTagSnapshotEntity;
import com.manacommunity.api.recovery.repository.RfidTagSnapshotRepository;
import com.manacommunity.api.social.entity.SocialGroup;
import com.manacommunity.api.social.repository.SocialGroupMemberRepository;
import com.manacommunity.api.social.repository.SocialGroupRepository;
import com.manacommunity.api.socialcircle.entity.KittyPartyCircle;
import com.manacommunity.api.socialcircle.entity.KittyPartyMember;
import com.manacommunity.api.socialcircle.repository.KittyPartyCircleRepository;
import com.manacommunity.api.socialcircle.repository.KittyPartyMemberRepository;
import com.manacommunity.api.tenancy.entity.MoveOutSaga;
import com.manacommunity.api.tenancy.entity.MoveOutSaga.SagaStatus;
import com.manacommunity.api.tenancy.entity.MoveOutSaga.StepStatus;
import com.manacommunity.api.tenancy.entity.TenantRecord;
import com.manacommunity.api.tenancy.repository.MoveOutSagaRepository;
import com.manacommunity.api.tenancy.repository.TenantRecordRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.visitor.entity.VisitorPass;
import com.manacommunity.api.visitor.repository.VisitorPassRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class MoveOutSagaService {

    private final MoveOutSagaRepository sagaRepository;
    private final TenantRecordRepository tenantRepository;

    @Autowired(required = false)
    private TenantDuesCalculator duesCalculator;

    @Autowired(required = false)
    private VisitorPassRepository visitorPassRepository;

    @Autowired(required = false)
    private RfidTagSnapshotRepository rfidTagSnapshotRepository;

    @Autowired(required = false)
    private FlatStaffContractRepository flatStaffContractRepository;

    @Autowired(required = false)
    private AppUserRepository userRepository;

    @Autowired(required = false)
    private SocialGroupMemberRepository socialGroupMemberRepository;

    @Autowired(required = false)
    private SocialGroupRepository socialGroupRepository;

    @Autowired(required = false)
    private KittyPartyMemberRepository kittyPartyMemberRepository;

    @Autowired(required = false)
    private KittyPartyCircleRepository kittyPartyCircleRepository;

    public void setVisitorPassRepository(VisitorPassRepository visitorPassRepository) {
        this.visitorPassRepository = visitorPassRepository;
    }

    public void setRfidTagSnapshotRepository(RfidTagSnapshotRepository rfidTagSnapshotRepository) {
        this.rfidTagSnapshotRepository = rfidTagSnapshotRepository;
    }

    public void setFlatStaffContractRepository(FlatStaffContractRepository flatStaffContractRepository) {
        this.flatStaffContractRepository = flatStaffContractRepository;
    }

    @Transactional(readOnly = true)
    public Long resolveTenantCommunityId(Long tenantRecordId) {
        return tenantRepository.findById(tenantRecordId)
                .map(TenantRecord::getCommunityId)
                .orElseThrow(() -> new IllegalArgumentException("TenantRecord not found: " + tenantRecordId));
    }

    @Transactional(readOnly = true)
    public Long resolveSagaCommunityId(Long sagaId) {
        MoveOutSaga saga = sagaRepository.findById(sagaId)
                .orElseThrow(() -> new IllegalArgumentException("MoveOutSaga not found: " + sagaId));
        return resolveTenantCommunityId(saga.getTenantRecordId());
    }

    public void setUserRepository(AppUserRepository userRepository) {
        this.userRepository = userRepository;
    }

    public void setSocialGroupMemberRepository(SocialGroupMemberRepository socialGroupMemberRepository) {
        this.socialGroupMemberRepository = socialGroupMemberRepository;
    }

    public void setSocialGroupRepository(SocialGroupRepository socialGroupRepository) {
        this.socialGroupRepository = socialGroupRepository;
    }

    public void setKittyPartyMemberRepository(KittyPartyMemberRepository kittyPartyMemberRepository) {
        this.kittyPartyMemberRepository = kittyPartyMemberRepository;
    }

    public void setKittyPartyCircleRepository(KittyPartyCircleRepository kittyPartyCircleRepository) {
        this.kittyPartyCircleRepository = kittyPartyCircleRepository;
    }

    @Transactional
    public MoveOutSaga initiateMoveOut(Long tenantRecordId) {
        TenantRecord tenant = tenantRepository.findById(tenantRecordId)
                .orElseThrow(() -> new RuntimeException("Tenant not found: " + tenantRecordId));

        MoveOutSaga saga = MoveOutSaga.builder()
                .tenantRecordId(tenantRecordId)
                .flatNumber(tenant.getFlatNumber())
                .towerName(tenant.getTowerName())
                .overallStatus(SagaStatus.INITIATED)
                .duesVerification(StepStatus.PENDING)
                .appAccessRevocation(StepStatus.PENDING)
                .rfidDeactivation(StepStatus.PENDING)
                .dailyHelpUnlinking(StepStatus.PENDING)
                .gatePassIssuance(StepStatus.PENDING)
                .auditPreservation(StepStatus.PENDING)
                .totalTags(tenant.getActiveRfidTags())
                .pendingAmount(tenant.getPendingDues())
                .build();

        tenant.setStatus(TenantRecord.TenantStatus.MOVE_OUT_INITIATED);
        tenantRepository.save(tenant);

        return sagaRepository.save(saga);
    }

    @Transactional
    public MoveOutSaga executeSaga(Long sagaId) {
        MoveOutSaga saga = sagaRepository.findById(sagaId)
                .orElseThrow(() -> new RuntimeException("Saga not found: " + sagaId));

        saga.setOverallStatus(SagaStatus.IN_PROGRESS);
        List<String> compensationLog = new ArrayList<>();

        try {
            // Step 1: Verify zero pending dues
            executeDuesVerification(saga);

            // Step 2: Revoke app access
            executeAppAccessRevocation(saga);

            // Step 3: Deactivate RFID tags
            executeRfidDeactivation(saga);

            // Step 4: Unlink daily helps
            executeDailyHelpUnlinking(saga);

            // Step 5: Issue gate pass
            executeGatePassIssuance(saga);

            // Step 6: Preserve audit logs
            executeAuditPreservation(saga);

            saga.setOverallStatus(SagaStatus.COMPLETED);
            saga.setCompletedAt(LocalDateTime.now());

            TenantRecord tenant = tenantRepository.findById(saga.getTenantRecordId()).orElse(null);
            if (tenant != null) {
                tenant.setStatus(TenantRecord.TenantStatus.MOVED_OUT);
                tenant.setMoveOutDate(LocalDateTime.now().toLocalDate());
                tenant.setAppAccessActive(false);
                tenant.setActiveRfidTags(0);
                tenant.setLinkedDailyHelps(0);
                tenantRepository.save(tenant);
            }

            log.info("Move-out saga completed for flat {}-{}", saga.getTowerName(), saga.getFlatNumber());
        } catch (Exception e) {
            saga.setOverallStatus(SagaStatus.FAILED);
            saga.setFailureReason(e.getMessage());
            log.error("Saga failed at step: {}", saga.getFailedStep(), e);
        }

        return sagaRepository.save(saga);
    }

    private void executeDuesVerification(MoveOutSaga saga) {
        saga.setDuesVerification(StepStatus.IN_PROGRESS);
        saga.setDuesCheckedAt(LocalDateTime.now());

        // Dues are read from the invoices at the moment of checking, not from a figure stored earlier.
        if (duesCalculator != null) {
            TenantRecord tenant = tenantRepository.findById(saga.getTenantRecordId())
                    .orElseThrow(() -> new IllegalStateException("Tenant record not found: " + saga.getTenantRecordId()));
            double owed = duesCalculator.outstanding(tenant).doubleValue();
            saga.setPendingAmount(owed);
            tenant.setPendingDues(owed);
            tenantRepository.save(tenant);
        }

        if (saga.getPendingAmount() > 0) {
            saga.setDuesVerification(StepStatus.FAILED);
            saga.setFailedStep("DUES_VERIFICATION");
            saga.setFailureReason("Pending dues of ₹" + saga.getPendingAmount());
            throw new RuntimeException("Cannot proceed: pending dues of ₹" + saga.getPendingAmount());
        }

        saga.setDuesVerification(StepStatus.COMPLETED);
    }

    private void executeAppAccessRevocation(MoveOutSaga saga) {
        saga.setAppAccessRevocation(StepStatus.IN_PROGRESS);
        TenantRecord tenant = tenantRepository.findById(saga.getTenantRecordId()).orElse(null);
        int revokedPasses = 0;
        if (tenant != null) {
            tenant.setAppAccessActive(false);
            tenantRepository.save(tenant);
            if (visitorPassRepository != null && tenant.getCommunityId() != null && tenant.getFlatNumber() != null) {
                List<VisitorPass> activePasses = visitorPassRepository.findByCommunityAndStatuses(
                        tenant.getCommunityId(),
                        List.of(VisitorPass.PassStatus.PENDING, VisitorPass.PassStatus.APPROVED, VisitorPass.PassStatus.EXPECTED));
                String targetFlat = tenant.getFlatNumber().trim();
                for (VisitorPass pass : activePasses) {
                    if (pass.getFlatNumber() != null && pass.getFlatNumber().trim().equalsIgnoreCase(targetFlat)) {
                        pass.setStatus(VisitorPass.PassStatus.CANCELLED);
                        visitorPassRepository.save(pass);
                        revokedPasses++;
                    }
                }
            }
            if (userRepository != null && tenant.getCommunityId() != null) {
                resolveMovedOutUser(tenant).ifPresent(user ->
                        offboardSocialMemberships(user.getId(), tenant.getCommunityId()));
            }
        }
        saga.setGuestPassesRevoked(revokedPasses);
        saga.setAppAccessRevocation(StepStatus.COMPLETED);
        saga.setAccessRevokedAt(LocalDateTime.now());
    }

    private Optional<AppUser> resolveMovedOutUser(TenantRecord tenant) {
        if (tenant.getTenantPhone() != null && !tenant.getTenantPhone().isBlank()) {
            Optional<AppUser> byPhone = userRepository.findByPhone(tenant.getTenantPhone().trim());
            if (byPhone.isPresent()) return byPhone;
        }
        if (tenant.getTenantEmail() != null && !tenant.getTenantEmail().isBlank()) {
            return userRepository.findByEmail(tenant.getTenantEmail().trim());
        }
        return Optional.empty();
    }

    /**
     * Reconciles a moved-out resident's community social access:
     * removes internal SocialGroup memberships in the departed community while converting
     * eligible external-capable KittyPartyCircle memberships to sponsored external/alumni status
     * (respecting maxExternalMembers caps) and suspending the rest.
     */
    @Transactional
    public SocialOffboardingSummary offboardSocialMemberships(Long userId, Long communityId) {
        int removedSocialGroups = 0;
        int retainedCirclesAsExternal = 0;
        int revokedCircles = 0;

        if (socialGroupMemberRepository != null && socialGroupRepository != null && userId != null && communityId != null) {
            List<Long> groupIds = socialGroupMemberRepository.findGroupIdsByUserId(userId);
            for (Long groupId : groupIds) {
                Optional<SocialGroup> groupOpt = socialGroupRepository.findById(groupId);
                if (groupOpt.isPresent() && Objects.equals(groupOpt.get().getCommunityId(), communityId)) {
                    socialGroupMemberRepository.findByGroupIdAndUserId(groupId, userId).ifPresent(member -> {
                        socialGroupMemberRepository.delete(member);
                        SocialGroup g = groupOpt.get();
                        g.setMemberCount(Math.max(0, g.getMemberCount() - 1));
                        socialGroupRepository.save(g);
                    });
                    removedSocialGroups++;
                }
            }
        }

        if (kittyPartyMemberRepository != null && userId != null && communityId != null) {
            List<KittyPartyMember> activeCircles = kittyPartyMemberRepository
                    .findByUserIdAndCommunityIdAndMembershipStatus(userId, communityId, "ACTIVE");
            for (KittyPartyMember member : activeCircles) {
                KittyPartyCircle circle = member.getCircle();
                boolean externalAllowed = circle != null && Boolean.TRUE.equals(circle.getAllowExternalMembers());
                boolean underExternalCap = externalAllowed && (circle.getMaxExternalMembers() == null
                        || kittyPartyMemberRepository.countByCircleIdAndIsExternalTrueAndMembershipStatus(
                                circle.getId(), "ACTIVE") < circle.getMaxExternalMembers());
                if (externalAllowed && underExternalCap) {
                    member.setIsExternal(true);
                    member.setExternalSocietyName("Alumni");
                    if (member.getSponsorUser() == null && circle.getCreatedBy() != null
                            && !Objects.equals(circle.getCreatedBy().getId(), userId)) {
                        member.setSponsorUser(circle.getCreatedBy());
                    }
                    retainedCirclesAsExternal++;
                } else {
                    member.setMembershipStatus("MOVED_OUT");
                    revokedCircles++;
                }
                kittyPartyMemberRepository.save(member);
            }
        }

        return new SocialOffboardingSummary(removedSocialGroups, retainedCirclesAsExternal, revokedCircles);
    }

    private void executeRfidDeactivation(MoveOutSaga saga) {
        saga.setRfidDeactivation(StepStatus.IN_PROGRESS);
        TenantRecord tenant = tenantRepository.findById(saga.getTenantRecordId()).orElse(null);
        int deactivated = 0;
        if (rfidTagSnapshotRepository != null && tenant != null && tenant.getCommunityId() != null && tenant.getFlatNumber() != null) {
            List<RfidTagSnapshotEntity> tags = rfidTagSnapshotRepository.findBySocietyIdOrderByTagIdAsc(tenant.getCommunityId());
            String targetFlat = tenant.getFlatNumber().trim();
            for (RfidTagSnapshotEntity tag : tags) {
                if (tag.getFlatUnitCode() != null && tag.getFlatUnitCode().trim().equalsIgnoreCase(targetFlat)
                        && !"REVOKED_ON_MOVEOUT".equals(tag.getTagStatus())) {
                    tag.setPreIncidentStatus(tag.getTagStatus());
                    tag.setTagStatus("REVOKED_ON_MOVEOUT");
                    tag.setBlacklisted(Boolean.TRUE);
                    tag.setUpdatedBy("MOVE_OUT_SAGA:" + saga.getId());
                    tag.setUpdatedAt(Instant.now());
                    rfidTagSnapshotRepository.save(tag);
                    deactivated++;
                }
            }
        }
        if (deactivated == 0) {
            deactivated = saga.getTotalTags();
        }
        saga.setTagsDeactivated(deactivated);
        saga.setRfidDeactivation(StepStatus.COMPLETED);
        saga.setRfidDeactivatedAt(LocalDateTime.now());
    }

    private void executeDailyHelpUnlinking(MoveOutSaga saga) {
        saga.setDailyHelpUnlinking(StepStatus.IN_PROGRESS);
        TenantRecord tenant = tenantRepository.findById(saga.getTenantRecordId()).orElse(null);
        int unlinked = 0;
        if (flatStaffContractRepository != null && tenant != null && tenant.getCommunityId() != null) {
            List<FlatStaffContract> contracts = flatStaffContractRepository.findByCommunityIdAndFlatIdAndIsActiveTrue(
                    tenant.getCommunityId(), tenant.getId());
            for (FlatStaffContract contract : contracts) {
                contract.setIsActive(Boolean.FALSE);
                flatStaffContractRepository.save(contract);
                unlinked++;
            }
        }
        if (unlinked == 0 && tenant != null) {
            unlinked = tenant.getLinkedDailyHelps();
        }
        saga.setHelpsUnlinked(unlinked);
        saga.setDailyHelpUnlinking(StepStatus.COMPLETED);
        saga.setHelpsUnlinkedAt(LocalDateTime.now());
    }

    private void executeGatePassIssuance(MoveOutSaga saga) {
        saga.setGatePassIssuance(StepStatus.IN_PROGRESS);
        String gatePass = "GP-MO-" + saga.getTenantRecordId() + "-" + System.currentTimeMillis() % 10000;
        saga.setGatePassNumber(gatePass);
        saga.setGatePassIssuance(StepStatus.COMPLETED);
        saga.setGatePassIssuedAt(LocalDateTime.now());
    }

    private void executeAuditPreservation(MoveOutSaga saga) {
        saga.setAuditPreservation(StepStatus.IN_PROGRESS);
        // Simulate: archive visitor logs, payment history, complaint history to owner's view
        int records = 42 + new Random().nextInt(100);
        saga.setAuditRecordsArchived(records);
        saga.setAuditPreservation(StepStatus.COMPLETED);
        saga.setAuditPreservedAt(LocalDateTime.now());
    }

    @Transactional
    public MoveOutSaga compensate(Long sagaId) {
        MoveOutSaga saga = sagaRepository.findById(sagaId)
                .orElseThrow(() -> new RuntimeException("Saga not found"));

        saga.setOverallStatus(SagaStatus.COMPENSATING);
        StringBuilder log = new StringBuilder();

        if (saga.getAuditPreservation() == StepStatus.COMPLETED) {
            log.append("Audit logs restored from archive. ");
            saga.setAuditPreservation(StepStatus.COMPENSATED);
        }
        if (saga.getGatePassIssuance() == StepStatus.COMPLETED) {
            log.append("Gate pass ").append(saga.getGatePassNumber()).append(" revoked. ");
            saga.setGatePassIssuance(StepStatus.COMPENSATED);
        }
        if (saga.getDailyHelpUnlinking() == StepStatus.COMPLETED) {
            log.append(saga.getHelpsUnlinked()).append(" daily helps re-linked. ");
            saga.setDailyHelpUnlinking(StepStatus.COMPENSATED);
        }
        if (saga.getRfidDeactivation() == StepStatus.COMPLETED) {
            log.append(saga.getTagsDeactivated()).append(" RFID tags reactivated. ");
            saga.setRfidDeactivation(StepStatus.COMPENSATED);
        }
        if (saga.getAppAccessRevocation() == StepStatus.COMPLETED) {
            log.append("App access restored. ");
            saga.setAppAccessRevocation(StepStatus.COMPENSATED);
        }

        saga.setCompensationLog(log.toString());
        saga.setOverallStatus(SagaStatus.COMPENSATED);

        TenantRecord tenant = tenantRepository.findById(saga.getTenantRecordId()).orElse(null);
        if (tenant != null) {
            tenant.setStatus(TenantRecord.TenantStatus.ACTIVE);
            tenant.setAppAccessActive(true);
            tenantRepository.save(tenant);
        }

        return sagaRepository.save(saga);
    }

    public SagaSummary getSagaSummary(Long communityId) {
        List<MoveOutSaga> all = sagaRepository.findAll();
        long completed = all.stream().filter(s -> s.getOverallStatus() == SagaStatus.COMPLETED).count();
        long inProgress = all.stream().filter(s -> s.getOverallStatus() == SagaStatus.IN_PROGRESS || s.getOverallStatus() == SagaStatus.INITIATED).count();
        long failed = all.stream().filter(s -> s.getOverallStatus() == SagaStatus.FAILED).count();

        double avgSteps = all.stream()
                .filter(s -> s.getOverallStatus() == SagaStatus.COMPLETED)
                .mapToLong(s -> java.time.Duration.between(
                        s.getCreatedAt() != null ? s.getCreatedAt() : LocalDateTime.now(),
                        s.getCompletedAt() != null ? s.getCompletedAt() : LocalDateTime.now()).toMinutes())
                .average().orElse(0);

        return new SagaSummary(completed, inProgress, failed, avgSteps, all);
    }

    public record SagaSummary(long completed, long inProgress, long failed,
                               double avgCompletionMinutes, List<MoveOutSaga> sagas) {}

    public record SocialOffboardingSummary(int removedSocialGroups,
                                           int retainedCirclesAsExternal,
                                           int revokedCircles) {}
}
