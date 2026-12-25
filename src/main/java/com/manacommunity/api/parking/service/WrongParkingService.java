package com.manacommunity.api.parking.service;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.notification.resident.ResidentNoticeRequested;
import com.manacommunity.api.notification.resident.ResidentNotifier;
import com.manacommunity.api.parking.entity.ParkingBay;
import com.manacommunity.api.parking.entity.ParkingBooking;
import com.manacommunity.api.parking.entity.ParkingViolationRecord;
import com.manacommunity.api.parking.entity.VehicleSticker;
import com.manacommunity.api.parking.repository.ParkingBayRepository;
import com.manacommunity.api.parking.repository.ParkingBookingRepository;
import com.manacommunity.api.parking.repository.ParkingViolationRecordRepository;
import com.manacommunity.api.parking.repository.VehicleStickerRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class WrongParkingService {

    private final ParkingBayRepository bayRepository;
    private final ParkingBookingRepository bookingRepository;
    private final VehicleStickerRepository stickerRepository;
    private final ParkingViolationRecordRepository violationRecordRepository;
    private final ResidentNotifier notifier;

    /**
     * Marks the visitor's booking, if the vehicle has one, and tells the registered owner, if there is one.
     * The answer claims only what was done, and never says whose vehicle it is.
     *
     * <p>Not one transaction: a notice that cannot be stored must not undo the report.</p>
     */
    public ViolationResult reportViolation(Long communityId, String vehicleNumber,
                                            String violationType, Long scannedBayId,
                                            Long reportedByGuardId) {
        if (vehicleNumber == null || vehicleNumber.isBlank()) {
            throw new InvalidInputException("Enter the vehicle number.");
        }
        if (violationType == null || violationType.isBlank()) {
            throw new InvalidInputException("Choose what is wrong with the parking.");
        }
        VehicleSticker sticker = stickerRepository.findByVehicle(communityId, vehicleNumber).orElse(null);
        ParkingBooking booking = bookingRepository.findActiveByVehicle(communityId, vehicleNumber).orElse(null);

        boolean isWrongSlot = "WRONG_SLOT".equals(violationType) && sticker != null && scannedBayId != null
                && !scannedBayId.equals(sticker.getAssignedBayId());

        boolean storedOnBooking = booking != null;
        if (storedOnBooking) {
            booking.setWrongParkDetected(true);
            booking.setViolationType(violationType);
            if (scannedBayId != null) {
                booking.setActualBayId(scannedBayId);
            }
            booking.setStatus("VIOLATION");
            bookingRepository.save(booking);
        }
        boolean recorded = storedOnBooking || sticker != null;
        if (recorded) {
            violationRecordRepository.save(ParkingViolationRecord.builder()
                    .communityId(communityId)
                    .bayId(scannedBayId)
                    .offendingVehicleNumber(vehicleNumber)
                    .offenderUserId(sticker != null ? sticker.getOwnerUserId() : null)
                    .offenderFlat(sticker != null ? sticker.getFlatNumber() : booking.getHostFlat())
                    .reporterUserId(reportedByGuardId != null ? reportedByGuardId : 0L)
                    .violationType(violationType)
                    .severity("MODERATE")
                    .status("REPORTED")
                    .remarks(describe(violationType))
                    .build());
        }
        boolean ownerNotified = sticker != null && notifier.notify(new ResidentNoticeRequested(
                sticker.getOwnerUserId(), communityId, "Please move your vehicle",
                "Your vehicle " + vehicleNumber + " was reported: " + describe(violationType) + ".", null));

        log.warn("Parking violation {} reported by {} for vehicle {} at bay {}: recorded={}, ownerNotified={}",
                violationType, reportedByGuardId, vehicleNumber, scannedBayId, recorded, ownerNotified);

        return new ViolationResult(recorded, ownerNotified, vehicleNumber, violationType, isWrongSlot,
                outcome(storedOnBooking, recorded, sticker != null, ownerNotified));
    }

    private static String outcome(boolean storedOnBooking, boolean recorded, boolean registered, boolean ownerNotified) {
        if (storedOnBooking) {
            return "The report is recorded on the visitor's booking. " + (ownerNotified
                    ? "The owner has been notified in the app." : "Nobody has been notified.");
        }
        if (!registered) {
            return "This vehicle is not registered here and has no visitor booking, "
                    + "so the report is not recorded and nobody has been notified.";
        }
        if (recorded) {
            return ownerNotified
                    ? "The owner has been notified in the app and the report has been recorded."
                    : "The report has been recorded, though the owner could not be notified.";
        }
        return ownerNotified
                ? "The owner has been notified in the app."
                : "The owner could not be notified, and the report is not recorded.";
    }

    private static String describe(String violationType) {
        return switch (violationType) {
            case "FIRE_LANE" -> "it is blocking a fire lane";
            case "WRONG_SLOT" -> "it is in somebody else's bay";
            case "DOUBLE_PARK" -> "it is double-parked";
            case "OVERSTAY" -> "it has stayed longer than allowed";
            default -> "it is parked where it should not be";
        };
    }

    public ViolationCheckResult checkVehicle(Long communityId, String vehicleNumber) {
        VehicleSticker sticker = stickerRepository.findByVehicle(communityId, vehicleNumber).orElse(null);

        if (sticker == null) {
            return new ViolationCheckResult(false, false, vehicleNumber, "UNKNOWN",
                    "NONE", "Vehicle not registered in community");
        }

        String assignedBayInfo = "NONE";
        if (sticker.getAssignedBayId() != null) {
            ParkingBay bay = bayRepository.findById(sticker.getAssignedBayId()).orElse(null);
            if (bay != null) {
                assignedBayInfo = bay.getBasement() + "-" + bay.getBayNumber();
            }
        }

        ParkingBay currentBay = bayRepository.findByCurrentVehicle(communityId, vehicleNumber).orElse(null);
        boolean isInCorrectSpot = currentBay != null && sticker.getAssignedBayId() != null
                && currentBay.getId().equals(sticker.getAssignedBayId());

        return new ViolationCheckResult(true, isInCorrectSpot, vehicleNumber,
                sticker.getFlatNumber(), assignedBayInfo,
                isInCorrectSpot ? "Vehicle is in assigned spot" : "Vehicle may be in wrong spot");
    }

    public List<ParkingBooking> getActiveViolations(Long communityId) {
        return bookingRepository.findByCommunityIdAndWrongParkDetectedTrueAndCheckOutTimeIsNull(communityId);
    }

    public record ViolationResult(boolean recorded, boolean ownerNotified, String vehicleNumber,
                                    String violationType, boolean isWrongSlot, String message) {}

    public record ViolationCheckResult(boolean registered, boolean inCorrectSpot, String vehicleNumber,
                                         String flatNumber, String assignedBay, String message) {

        /** For people who may know whether a vehicle belongs here, but not whose it is. */
        public ViolationCheckResult withoutOwner() {
            return new ViolationCheckResult(registered, inCorrectSpot, vehicleNumber, null, null, message);
        }
    }
}
