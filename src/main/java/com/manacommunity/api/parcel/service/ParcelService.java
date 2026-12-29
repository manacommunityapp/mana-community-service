package com.manacommunity.api.parcel.service;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.parcel.entity.ParcelRecord;
import com.manacommunity.api.parcel.repository.ParcelRecordRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class ParcelService {

    private final ParcelRecordRepository repo;
    private final SecureRandom random = new SecureRandom();

    @Transactional
    public ParcelRecord receiveParcel(Long communityId, String flatNo, String courierName, String trackingNumber, Long guardId) {
        return repo.save(ParcelRecord.builder()
                .communityId(communityId)
                .flatNo(flatNo)
                .courierName(courierName)
                .trackingNumber(trackingNumber)
                .receivedByGuardId(guardId)
                .build());
    }

    /**
     * Records a parcel held at the gate desk (e.g. from Leave-at-Gate handoff)
     * and generates a 24-hour 6-digit resident pickup OTP immediately.
     */
    @Transactional
    public ParcelRecord receiveParcelWithOtp(
            Long communityId,
            String flatNo,
            Long residentUserId,
            String courierName,
            String trackingNumber,
            Long guardId,
            String photoUrl) {
        String otp = String.format("%06d", random.nextInt(1_000_000));
        return repo.save(ParcelRecord.builder()
                .communityId(communityId)
                .flatNo(flatNo)
                .residentUserId(residentUserId)
                .courierName(courierName)
                .trackingNumber(trackingNumber)
                .receivedByGuardId(guardId)
                .photoUrl(photoUrl)
                .status("AWAITING_PICKUP")
                .collectionOtp(otp)
                .otpExpiresAt(LocalDateTime.now().plusHours(24))
                .build());
    }

    @Transactional
    public ParcelRecord generateCollectionOtp(Long parcelId) {
        return generateCollectionOtp(parcelId, null);
    }

    @Transactional
    public ParcelRecord generateCollectionOtp(Long parcelId, Long expectedCommunityId) {
        return generateCollectionOtp(parcelId, expectedCommunityId, null, null);
    }

    /**
     * Issues a pickup OTP. Staff pass a null {@code residentUserId}; a resident may only get the
     * OTP for a parcel addressed to them, or to their flat when the gate did not name a person.
     * Anyone else's parcel answers "not found", so a resident cannot collect a neighbour's parcel.
     */
    @Transactional
    public ParcelRecord generateCollectionOtp(Long parcelId, Long expectedCommunityId, Long residentUserId, String residentFlatNo) {
        ParcelRecord parcel = repo.findById(parcelId)
                .orElseThrow(() -> new ResourceNotFoundException("ParcelRecord", parcelId));
        if (expectedCommunityId != null && !expectedCommunityId.equals(parcel.getCommunityId())) {
            throw new org.springframework.security.access.AccessDeniedException("Cross-community parcel OTP access denied.");
        }
        if (residentUserId != null && !belongsTo(parcel, residentUserId, residentFlatNo)) {
            throw new ResourceNotFoundException("ParcelRecord", parcelId);
        }
        String otp = String.format("%06d", random.nextInt(1_000_000));
        parcel.setCollectionOtp(otp);
        parcel.setOtpExpiresAt(LocalDateTime.now().plusHours(24));
        return repo.save(parcel);
    }

    @Transactional
    public ParcelRecord collectParcel(Long parcelId, String otp) {
        return collectParcel(parcelId, otp, null);
    }

    @Transactional
    public ParcelRecord collectParcel(Long parcelId, String otp, Long expectedCommunityId) {
        ParcelRecord parcel = repo.findById(parcelId)
                .orElseThrow(() -> new ResourceNotFoundException("ParcelRecord", parcelId));
        if (expectedCommunityId != null && !expectedCommunityId.equals(parcel.getCommunityId())) {
            throw new org.springframework.security.access.AccessDeniedException("Cross-community parcel collection denied.");
        }
        if (parcel.getCollectionOtp() == null || !parcel.getCollectionOtp().equals(otp)) {
            throw new InvalidInputException("Invalid OTP");
        }
        if (parcel.getOtpExpiresAt() != null && LocalDateTime.now().isAfter(parcel.getOtpExpiresAt())) {
            throw new InvalidInputException("OTP has expired");
        }
        parcel.setStatus("COLLECTED");
        parcel.setCollectedAt(LocalDateTime.now());
        return repo.save(parcel);
    }

    @Transactional
    public ParcelRecord save(ParcelRecord parcel) {
        return repo.save(parcel);
    }

    /** Whether this parcel is the resident's: addressed to them, or to their flat when no person was named. */
    public static boolean isResidentsParcel(ParcelRecord parcel, Long userId, String flatNo) {
        return belongsTo(parcel, userId, flatNo);
    }

    static boolean belongsTo(ParcelRecord parcel, Long userId, String flatNo) {
        if (parcel.getResidentUserId() != null) return parcel.getResidentUserId().equals(userId);
        return flatNo != null && !flatNo.isBlank() && parcel.getFlatNo() != null
                && parcel.getFlatNo().trim().equalsIgnoreCase(flatNo.trim());
    }

    @Transactional(readOnly = true)
    public List<ParcelRecord> getAllParcels(Long communityId) {
        return repo.findByCommunityIdOrderByCreatedAtDesc(communityId);
    }

    /** A resident's parcels waiting at the gate: addressed to them, or to their flat with no named person. */
    @Transactional(readOnly = true)
    public List<ParcelRecord> getResidentParcels(Long communityId, Long userId, String flatNo) {
        if (flatNo == null || flatNo.isBlank()) return List.of();
        return repo.findByCommunityIdAndFlatNoAndStatusOrderByCreatedAtDesc(communityId, flatNo.trim(), "AWAITING_PICKUP")
                .stream().filter(p -> belongsTo(p, userId, flatNo)).toList();
    }

    @Transactional(readOnly = true)
    public List<ParcelRecord> getPendingParcels(Long communityId, String flatNo) {
        if (flatNo != null && !flatNo.isBlank()) {
            return repo.findByCommunityIdAndFlatNoAndStatusOrderByCreatedAtDesc(communityId, flatNo, "AWAITING_PICKUP");
        }
        return repo.findByCommunityIdOrderByCreatedAtDesc(communityId);
    }
}
