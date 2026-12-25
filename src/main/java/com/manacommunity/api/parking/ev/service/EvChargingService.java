package com.manacommunity.api.parking.ev.service;

import com.manacommunity.api.cfbos.shared.exception.CfbosException;
import com.manacommunity.api.cfbos.wallet.engine.WalletEngine;
import com.manacommunity.api.cfbos.wallet.entity.CfbosWallet;
import com.manacommunity.api.cfbos.wallet.entity.CfbosWalletTransaction;
import com.manacommunity.api.cfbos.wallet.enums.WalletTransactionType;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.parking.entity.ResidentVehicle;
import com.manacommunity.api.parking.ev.dto.*;
import com.manacommunity.api.parking.ev.engine.EvBillingEngine;
import com.manacommunity.api.parking.ev.entity.EvCharger;
import com.manacommunity.api.parking.ev.entity.EvChargerBooking;
import com.manacommunity.api.parking.ev.entity.EvChargingRate;
import com.manacommunity.api.parking.ev.entity.EvChargingSession;
import com.manacommunity.api.parking.ev.entity.EvTelemetryHeartbeat;
import com.manacommunity.api.parking.ev.repository.EvChargerBookingRepository;
import com.manacommunity.api.parking.ev.repository.EvChargerRepository;
import com.manacommunity.api.parking.ev.repository.EvChargingRateRepository;
import com.manacommunity.api.parking.ev.repository.EvChargingSessionRepository;
import com.manacommunity.api.parking.ev.repository.EvTelemetryHeartbeatRepository;
import com.manacommunity.api.parking.repository.ResidentVehicleRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class EvChargingService {

    private final EvChargerRepository chargerRepository;
    private final EvChargerBookingRepository chargerBookingRepository;
    private final EvChargingRateRepository rateRepository;
    private final EvChargingSessionRepository sessionRepository;
    private final EvTelemetryHeartbeatRepository heartbeatRepository;
    private final ResidentVehicleRepository vehicleRepository;
    private final WalletEngine walletEngine;
    private final EvBillingEngine billingEngine;

    @Transactional
    public java.util.Map<String, Object> bookChargerSlot(
            AppUser resident,
            Long chargerId,
            String vehicleNumber,
            java.time.LocalDate date,
            java.time.LocalTime startTime,
            Integer durationHours) {
        Long communityId = resident != null && resident.getCommunity() != null ? resident.getCommunity().getId() : null;
        if (communityId == null) {
            throw new InvalidInputException("Resident community is required");
        }
        if (chargerId == null || chargerId <= 0) {
            throw new InvalidInputException("chargerId is required");
        }
        if (vehicleNumber == null || vehicleNumber.isBlank()) {
            throw new InvalidInputException("vehicleNumber is required");
        }
        if (date == null || startTime == null) {
            throw new InvalidInputException("date and startTime are required");
        }
        int hours = durationHours != null ? durationHours : 1;
        if (hours < 1 || hours > 24) {
            throw new InvalidInputException("durationHours must be between 1 and 24");
        }
        EvCharger charger = chargerRepository.findByIdAndCommunityId(chargerId, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("EvCharger", chargerId));

        java.time.LocalTime endTime = startTime.plusHours(hours);
        boolean conflict = chargerBookingRepository
                .findByCommunityIdAndChargerIdAndBookingDateAndStatus(communityId, chargerId, date, "CONFIRMED")
                .stream()
                .anyMatch(existing -> {
                    java.time.LocalTime existingStart = existing.getStartTime();
                    java.time.LocalTime existingEnd = existingStart.plusHours(
                            existing.getDurationHours() != null ? existing.getDurationHours() : 1);
                    return startTime.isBefore(existingEnd) && endTime.isAfter(existingStart);
                });
        if (conflict) {
            throw new InvalidInputException("Selected EV charger is already reserved for that time window");
        }

        EvChargerBooking saved = chargerBookingRepository.save(EvChargerBooking.builder()
                .communityId(communityId)
                .chargerId(charger.getId())
                .residentId(resident.getId())
                .vehicleNumber(vehicleNumber.trim().toUpperCase(java.util.Locale.ROOT))
                .bookingDate(date)
                .startTime(startTime)
                .durationHours(hours)
                .status("CONFIRMED")
                .build());

        java.util.Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("bookingId", saved.getId());
        out.put("chargerId", saved.getChargerId());
        out.put("vehicleNumber", saved.getVehicleNumber());
        out.put("date", saved.getBookingDate().toString());
        out.put("startTime", saved.getStartTime().toString());
        out.put("durationHours", saved.getDurationHours());
        out.put("status", saved.getStatus());
        return out;
    }

    // ── Session Lifecycle ─────────────────────────────────────────────────────

    @Transactional
    public EvChargingSessionResponse startSession(AppUser resident, StartChargingRequest request) {
        Long communityId = resident.getCommunity() != null ? resident.getCommunity().getId() : null;
        if (communityId == null) throw new InvalidInputException("Resident community is required");
        EvCharger charger = chargerRepository.findByIdAndCommunityId(request.chargerId(), communityId)
                .orElseThrow(() -> new ResourceNotFoundException("EvCharger", request.chargerId()));

        if (charger.getStatus() != EvCharger.ChargerStatus.AVAILABLE) {
            throw new InvalidInputException("Charger is currently " + charger.getStatus() + " and cannot start a new session");
        }

        // Check active resident session
        sessionRepository.findFirstByResidentIdAndStatus(resident.getId(), EvChargingSession.SessionStatus.ACTIVE)
                .ifPresent(s -> {
                    throw new InvalidInputException("Resident already has an active EV charging session (ID: " + s.getId() + ")");
                });

        // Validate wallet balance against minimum required charge
        EvChargingRate rateConfig = rateRepository.findFirstByCommunityIdAndActiveTrue(resident.getCommunity().getId())
                .orElse(null);
        BigDecimal minBalanceRequired = rateConfig != null ? rateConfig.getMinimumBillAmount() : new BigDecimal("20.00");

        CfbosWallet wallet = walletEngine.getOrCreateWallet(resident.getId());
        if (wallet.getBalance().compareTo(minBalanceRequired) < 0) {
            throw new CfbosException("Insufficient wallet balance to start charging. Minimum balance required: " + minBalanceRequired + ", Available: " + wallet.getBalance());
        }

        ResidentVehicle vehicle = null;
        if (request.vehicleId() != null) {
            vehicle = vehicleRepository.findById(request.vehicleId())
                    .filter(v -> resident.getId().equals(v.getOwner().getId())
                            && communityId.equals(v.getCommunity().getId()))
                    .orElseThrow(() -> new ResourceNotFoundException("ResidentVehicle", request.vehicleId()));
        }

        double startMeter = request.currentMeterReading() != null ? request.currentMeterReading() : (charger.getLatestMeterKwh() != null ? charger.getLatestMeterKwh() : 0.0);

        EvChargingSession session = EvChargingSession.builder()
                .community(resident.getCommunity())
                .charger(charger)
                .resident(resident)
                .vehicle(vehicle)
                .startedAt(LocalDateTime.now())
                .startMeterKwh(startMeter)
                .status(EvChargingSession.SessionStatus.ACTIVE)
                .build();

        session = sessionRepository.save(session);

        charger.setStatus(EvCharger.ChargerStatus.CHARGING);
        chargerRepository.save(charger);

        log.info("EV Charging session started: id={} resident={} charger={}",
                session.getId(), resident.getFullName(), charger.getDeviceId());

        return EvChargingSessionResponse.from(session);
    }

    @Transactional
    public EvChargingSessionResponse stopSession(AppUser resident, Long sessionId, StopChargingRequest request) {
        EvChargingSession session = sessionRepository.findByIdAndResidentId(sessionId, resident.getId())
                .orElseThrow(() -> new ResourceNotFoundException("EvChargingSession", sessionId));

        if (session.getStatus() != EvChargingSession.SessionStatus.ACTIVE) {
            throw new InvalidInputException("Session is not active (current status: " + session.getStatus() + ")");
        }

        LocalDateTime endedAt = LocalDateTime.now();
        double endMeter = request.finalMeterReading() != null ? request.finalMeterReading() : session.getStartMeterKwh();
        double totalKwh = billingEngine.calculateKwh(session.getStartMeterKwh(), endMeter);

        EvChargingRate rateConfig = rateRepository.findFirstByCommunityIdAndActiveTrue(session.getCommunity().getId())
                .orElse(null);

        BigDecimal totalCost = billingEngine.calculateCost(totalKwh, session.getStartedAt(), endedAt, rateConfig);

        // Debit resident's CFBOS wallet
        String narration = "EV Charging Session #" + session.getId() + " (" + totalKwh + " kWh @ Slot " +
                (session.getCharger().getParkingSlot() != null ? session.getCharger().getParkingSlot().getSlotNumber() : "N/A") + ")";

        CfbosWalletTransaction txn = walletEngine.debitWallet(
                session.getResident().getId(),
                totalCost,
                WalletTransactionType.EV_CHARGING,
                "EV_CHARGING",
                session.getId(),
                narration
        );

        session.setEndedAt(endedAt);
        session.setEndMeterKwh(endMeter);
        session.setTotalKwh(totalKwh);
        session.setTotalCost(totalCost);
        session.setStatus(EvChargingSession.SessionStatus.COMPLETED);
        session.setCfbosWalletTransactionId(txn != null ? txn.getId() : null);
        session.setStopReason(request.stopReason() != null ? request.stopReason() : "USER_STOP");

        session = sessionRepository.save(session);

        // Reset charger status
        EvCharger charger = session.getCharger();
        charger.setStatus(EvCharger.ChargerStatus.AVAILABLE);
        charger.setCurrentPowerKw(BigDecimal.ZERO);
        charger.setLatestMeterKwh(endMeter);
        chargerRepository.save(charger);

        log.info("EV Charging session completed: id={} kwh={} cost={} txnId={}",
                session.getId(), totalKwh, totalCost, txn != null ? txn.getId() : null);

        return EvChargingSessionResponse.from(session);
    }

    /**
     * Reconciles a mid-charge utility power-cut interruption by settling partial kWh consumed
     * up to the last OCPP meter reading, debiting the wallet once, and placing the charger in FAULT
     * until power/telemetry restores.
     */
    @Transactional
    public EvChargingSessionResponse handlePowerCutInterruption(Long sessionId, Double lastMeterReadingKwh) {
        EvChargingSession session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new ResourceNotFoundException("EvChargingSession", sessionId));
        if (session.getStatus() != EvChargingSession.SessionStatus.ACTIVE) {
            throw new InvalidInputException("Cannot settle power cut for non-active session " + sessionId);
        }

        LocalDateTime endedAt = LocalDateTime.now();
        double endMeter = lastMeterReadingKwh != null ? lastMeterReadingKwh : session.getStartMeterKwh();
        double partialKwh = billingEngine.calculateKwh(session.getStartMeterKwh(), endMeter);
        EvChargingRate rateConfig = rateRepository.findFirstByCommunityIdAndActiveTrue(session.getCommunity().getId())
                .orElse(null);

        // Charge proportionally for delivered energy; avoid penalizing minimum fee if zero kWh was delivered during outage
        BigDecimal settledCost = partialKwh <= 0.0
                ? BigDecimal.ZERO
                : billingEngine.calculateCost(partialKwh, session.getStartedAt(), endedAt, rateConfig);

        Long txnId = null;
        if (settledCost.compareTo(BigDecimal.ZERO) > 0) {
            CfbosWalletTransaction txn = walletEngine.debitWallet(
                    session.getResident().getId(),
                    settledCost,
                    WalletTransactionType.EV_CHARGING,
                    "EV_POWER_CUT_SETTLEMENT",
                    session.getId(),
                    "EV partial charge before POWER_CUT (" + partialKwh + " kWh)"
            );
            txnId = txn != null ? txn.getId() : null;
        }

        session.setEndedAt(endedAt);
        session.setEndMeterKwh(endMeter);
        session.setTotalKwh(partialKwh);
        session.setTotalCost(settledCost);
        session.setStatus(EvChargingSession.SessionStatus.COMPLETED);
        session.setStopReason("POWER_CUT");
        session.setCfbosWalletTransactionId(txnId);
        session = sessionRepository.save(session);

        EvCharger charger = session.getCharger();
        charger.setStatus(EvCharger.ChargerStatus.FAULT);
        charger.setCurrentPowerKw(BigDecimal.ZERO);
        charger.setLatestMeterKwh(endMeter);
        charger.setLastFaultCode("POWER_CUT");
        chargerRepository.save(charger);

        return EvChargingSessionResponse.from(session);
    }

    public record OverstayPenaltyResult(
            Long sessionId,
            boolean penaltyTriggered,
            long chargeableIdleMinutes,
            BigDecimal penaltyAmount,
            Long walletTxnId
    ) {}

    /**
     * Triggers an automatic overstay penalty when a vehicle stays plugged in past
     * 100% State-of-Charge beyond the grace window.
     */
    @Transactional
    public OverstayPenaltyResult evaluateIdleOverstayPenalty(
            Long sessionId,
            BigDecimal stateOfChargePercent,
            long idleMinutesPastGrace,
            BigDecimal penaltyPerHour
    ) {
        EvChargingSession session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new ResourceNotFoundException("EvChargingSession", sessionId));

        if (stateOfChargePercent == null || stateOfChargePercent.compareTo(new BigDecimal("100")) < 0
                || idleMinutesPastGrace <= 0) {
            return new OverstayPenaltyResult(sessionId, false, 0L, BigDecimal.ZERO, null);
        }

        BigDecimal hourlyRate = penaltyPerHour != null ? penaltyPerHour : new BigDecimal("60.00");
        BigDecimal penalty = hourlyRate.multiply(BigDecimal.valueOf(idleMinutesPastGrace))
                .divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP);

        CfbosWalletTransaction txn = walletEngine.debitWallet(
                session.getResident().getId(),
                penalty,
                WalletTransactionType.EV_CHARGING,
                "EV_OVERSTAY_PENALTY",
                session.getId(),
                "EV 100% SoC idle overstay penalty (" + idleMinutesPastGrace + " min)"
        );

        EvCharger charger = session.getCharger();
        charger.setStatus(EvCharger.ChargerStatus.OCCUPIED_IDLE);
        chargerRepository.save(charger);

        return new OverstayPenaltyResult(
                sessionId, true, idleMinutesPastGrace, penalty, txn != null ? txn.getId() : null);
    }

    // ── Telemetry Ingestion ───────────────────────────────────────────────────

    @Transactional
    public void processTelemetry(EvTelemetryRequest request) {
        EvCharger charger = chargerRepository.findByDeviceId(request.deviceId())
                .orElseThrow(() -> new ResourceNotFoundException("No EV charger found with deviceId: " + request.deviceId()));

        Optional<EvChargingSession> activeSessionOpt = sessionRepository
                .findFirstByChargerIdAndStatus(charger.getId(), EvChargingSession.SessionStatus.ACTIVE);

        Long sessionId = activeSessionOpt.map(EvChargingSession::getId).orElse(null);

        // Save Heartbeat Log
        EvTelemetryHeartbeat heartbeat = EvTelemetryHeartbeat.builder()
                .chargerId(charger.getId())
                .sessionId(sessionId)
                .timestamp(request.timestamp() != null ? request.timestamp() : LocalDateTime.now())
                .powerKw(request.powerKw() != null ? request.powerKw() : BigDecimal.ZERO)
                .voltage(request.voltage())
                .currentAmps(request.currentAmps())
                .temperatureCelsius(request.temperatureCelsius())
                .meterReadingKwh(request.meterReadingKwh())
                .stateOfChargePercent(request.stateOfChargePercent())
                .errorCode(request.errorCode())
                .build();

        heartbeatRepository.save(heartbeat);

        // Update live metrics on Charger
        charger.setLatestMeterKwh(request.meterReadingKwh());
        if (request.powerKw() != null) {
            charger.setCurrentPowerKw(request.powerKw());
        }
        charger.setLastHeartbeatAt(request.timestamp() != null ? request.timestamp() : LocalDateTime.now());
        charger.setLastFaultCode(request.errorCode());

        // Evaluate Status
        if (request.errorCode() != null && !request.errorCode().isBlank()) {
            charger.setStatus(EvCharger.ChargerStatus.FAULT);
        } else if (activeSessionOpt.isPresent()) {
            BigDecimal p = request.powerKw() != null ? request.powerKw() : BigDecimal.ZERO;
            if (p.compareTo(new BigDecimal("0.05")) > 0) {
                charger.setStatus(EvCharger.ChargerStatus.CHARGING);
            } else {
                charger.setStatus(EvCharger.ChargerStatus.OCCUPIED_IDLE);
            }
        } else {
            charger.setStatus(EvCharger.ChargerStatus.AVAILABLE);
        }

        chargerRepository.save(charger);
    }

    @Transactional(readOnly = true)
    public EvLiveTelemetryResponse getLiveTelemetry(Long chargerId, Long communityId) {
        EvCharger charger = chargerRepository.findByIdAndCommunityId(chargerId, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("EvCharger", chargerId));

        List<EvTelemetryHeartbeat> recent = heartbeatRepository.findTop20ByChargerIdOrderByTimestampDesc(chargerId);
        EvTelemetryHeartbeat latest = recent.isEmpty() ? null : recent.get(0);

        return new EvLiveTelemetryResponse(
                charger.getId(),
                charger.getDeviceId(),
                charger.getStatus(),
                charger.getCurrentPowerKw(),
                latest != null ? latest.getVoltage() : null,
                latest != null ? latest.getCurrentAmps() : null,
                latest != null ? latest.getTemperatureCelsius() : null,
                charger.getLatestMeterKwh(),
                latest != null ? latest.getStateOfChargePercent() : null,
                charger.getLastHeartbeatAt()
        );
    }

    // ── Queries ───────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<EvChargingSessionResponse> getMySessions(Long residentId) {
        return sessionRepository.findByResidentIdOrderByStartedAtDesc(residentId)
                .stream()
                .map(EvChargingSessionResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public java.util.Optional<EvChargingSessionResponse> getActiveSession(Long residentId) {
        return sessionRepository.findFirstByResidentIdAndStatus(residentId, EvChargingSession.SessionStatus.ACTIVE)
                .map(EvChargingSessionResponse::from);
    }

    @Transactional(readOnly = true)
    public Page<EvChargingSessionResponse> getCommunitySessions(Long communityId, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by("startedAt").descending());
        return sessionRepository.findByCommunityIdOrderByStartedAtDesc(communityId, pageable)
                .map(EvChargingSessionResponse::from);
    }

    @Transactional(readOnly = true)
    public List<EvChargerResponse> getChargers(Long communityId) {
        return chargerRepository.findByCommunityIdOrderByCreatedAtDesc(communityId)
                .stream()
                .map(EvChargerResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public EvChargerResponse getCharger(Long chargerId) {
        EvCharger charger = chargerRepository.findById(chargerId)
                .orElseThrow(() -> new ResourceNotFoundException("EvCharger", chargerId));
        return EvChargerResponse.from(charger);
    }
}
