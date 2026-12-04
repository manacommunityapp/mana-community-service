package com.manacommunity.api.parcel.service;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.parcel.entity.ParcelRecord;
import com.manacommunity.api.parcel.repository.ParcelRecordRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Random;

@Service
@RequiredArgsConstructor
public class ParcelService {

    private final ParcelRecordRepository repo;
    private final Random random = new Random();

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
        ParcelRecord parcel = repo.findById(parcelId)
                .orElseThrow(() -> new ResourceNotFoundException("ParcelRecord", parcelId));
        if (expectedCommunityId != null && !expectedCommunityId.equals(parcel.getCommunityId())) {
            throw new org.springframework.security.access.AccessDeniedException("Cross-community parcel OTP access denied.");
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

    @Transactional(readOnly = true)
    public List<ParcelRecord> getPendingParcels(Long communityId, String flatNo) {
        if (flatNo != null && !flatNo.isBlank()) {
            return repo.findByCommunityIdAndFlatNoAndStatusOrderByCreatedAtDesc(communityId, flatNo, "AWAITING_PICKUP");
        }
        return repo.findByCommunityIdOrderByCreatedAtDesc(communityId);
    }
}
