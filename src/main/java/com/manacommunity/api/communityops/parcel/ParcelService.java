package com.manacommunity.api.communityops.parcel;

import com.manacommunity.api.notification.orchestrator.NotificationDtos.UnifiedNotificationRequest;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationCategory;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationPriority;
import com.manacommunity.api.notification.orchestrator.UnifiedNotificationService;
import com.manacommunity.api.parcel.entity.ParcelRecord;
import com.manacommunity.api.parcel.repository.ParcelRecordRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * The office's parcel desk (web admin and the Ops screens). Since V733 it works on the same parcels
 * as Mana Gate ({@code parcel_record}), so a parcel logged at either place is seen at both, in the
 * resident's Package Room and in the control-room counts.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ParcelService {

    static final String AWAITING = "AWAITING_PICKUP";
    static final String COLLECTED = "COLLECTED";

    private final ParcelRecordRepository repo;
    private final ObjectProvider<UnifiedNotificationService> notificationServiceProvider;
    private final SecureRandom random = new SecureRandom();

    /** Logs a parcel at the desk with a pickup code, and sends the code to the named resident. */
    @Transactional
    public ParcelRecord receive(Long communityId, Long staffUserId, ParcelReceiveRequest req) {
        if (req == null || req.flatNumber() == null || req.flatNumber().isBlank()) {
            throw new IllegalArgumentException("Flat number is required.");
        }
        String otp = String.format("%06d", random.nextInt(1_000_000));
        ParcelRecord parcel = repo.save(ParcelRecord.builder()
                .communityId(communityId)
                .flatNo(req.flatNumber().trim())
                .residentUserId(req.residentUserId())
                .senderName(req.senderName())
                .courierName(req.courierName())
                .trackingNumber(req.trackingNumber())
                .description(req.description())
                .notes(req.notes())
                .receivedByGuardId(staffUserId)
                .status(AWAITING)
                .collectionOtp(otp)
                .build());
        log.info("[Parcel] received id={} flat={}", parcel.getId(), parcel.getFlatNo());

        if (parcel.getResidentUserId() != null) {
            try {
                UnifiedNotificationService notif = notificationServiceProvider.getIfAvailable();
                if (notif != null) {
                    notif.orchestrate(UnifiedNotificationRequest.builder()
                            .recipientUserId(parcel.getResidentUserId())
                            .category(NotificationCategory.GATE_ACCESS)
                            .priority(NotificationPriority.HIGH)
                            .title("Parcel Arrived at Gate")
                            .body(String.format("Parcel from %s (%s) is at the gate. Show OTP %s to collect.",
                                    req.courierName() != null ? req.courierName() : "Courier",
                                    req.senderName() != null ? req.senderName() : "Sender",
                                    otp))
                            .data(Map.of("parcelId", parcel.getId(), "flatNumber", parcel.getFlatNo()))
                            .actionUrl("/visitors/packages")
                            .build());
                }
            } catch (Exception e) {
                log.warn("[Parcel] Failed to dispatch pickup notification for parcel {}: {}", parcel.getId(), e.getMessage());
            }
        }
        return parcel;
    }

    @Transactional
    public ParcelRecord acknowledge(Long parcelId, Long userId, String otp) {
        return acknowledge(parcelId, userId, otp, null, false, null);
    }

    /**
     * Records a pickup with the parcel's code. Staff can confirm any parcel in their society; a
     * resident only their own (addressed to them, or to their flat when no person was named).
     */
    @Transactional
    public ParcelRecord acknowledge(Long parcelId, Long userId, String otp, Long expectedCommunityId,
                                    boolean isStaff, String residentFlatNo) {
        ParcelRecord parcel = repo.findById(parcelId)
                .orElseThrow(() -> new IllegalArgumentException("Parcel not found"));
        if (expectedCommunityId != null && !expectedCommunityId.equals(parcel.getCommunityId())) {
            throw new org.springframework.security.access.AccessDeniedException("Cross-community parcel acknowledgement denied.");
        }
        if (!isStaff && !com.manacommunity.api.parcel.service.ParcelService.isResidentsParcel(parcel, userId, residentFlatNo)) {
            throw new org.springframework.security.access.AccessDeniedException("Not authorized to acknowledge another resident's parcel.");
        }
        if (COLLECTED.equals(parcel.getStatus())) throw new IllegalStateException("Already picked up");
        if (otp == null || parcel.getCollectionOtp() == null || !otp.trim().equals(parcel.getCollectionOtp())) {
            throw new IllegalArgumentException("Invalid OTP");
        }
        if (parcel.getOtpExpiresAt() != null && LocalDateTime.now().isAfter(parcel.getOtpExpiresAt())) {
            throw new IllegalArgumentException("OTP has expired");
        }
        parcel.setStatus(COLLECTED);
        parcel.setCollectedByUserId(userId);
        parcel.setCollectedAt(LocalDateTime.now());
        return repo.save(parcel);
    }

    /** The resident's parcels waiting at the desk or gate. */
    public List<ParcelRecord> getMyParcels(Long communityId, Long userId, String flatNo) {
        if (flatNo == null || flatNo.isBlank()) return List.of();
        return repo.findByCommunityIdAndFlatNoAndStatusOrderByCreatedAtDesc(communityId, flatNo.trim(), AWAITING).stream()
                .filter(p -> com.manacommunity.api.parcel.service.ParcelService.isResidentsParcel(p, userId, flatNo))
                .toList();
    }

    /** Every parcel waiting at the desk or gate for the society. */
    public List<ParcelRecord> getPendingForCommunity(Long communityId) {
        return repo.findByCommunityIdAndStatusOrderByCreatedAtDesc(communityId, AWAITING);
    }

    public List<ParcelRecord> getPendingForFlat(Long communityId, String flatNumber) {
        return repo.findByCommunityIdAndFlatNoAndStatusOrderByCreatedAtDesc(communityId, flatNumber, AWAITING);
    }

    public long countPending(Long communityId) {
        return repo.countByCommunityIdAndStatus(communityId, AWAITING);
    }

    public long countCollected(Long communityId) {
        return repo.countByCommunityIdAndStatus(communityId, COLLECTED);
    }
}
