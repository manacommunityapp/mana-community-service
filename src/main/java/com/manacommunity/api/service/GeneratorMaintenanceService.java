package com.manacommunity.api.service;

import com.manacommunity.api.dto.GeneratorDtos.*;
import com.manacommunity.api.model.*;
import com.manacommunity.api.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@Service("generatorMaintenanceService")
@RequiredArgsConstructor
public class GeneratorMaintenanceService {

    private final GeneratorAssetRepository generatorAssetRepository;
    private final GeneratorRunLogRepository generatorRunLogRepository;
    private final GeneratorServiceRecordRepository generatorServiceRecordRepository;
    private final GeneratorFuelRefillRepository generatorFuelRefillRepository;
    private final GeneratorAmcContractRepository generatorAmcContractRepository;

    /** The community's registered generators. Empty until someone registers one; reading never creates any. */
    @Transactional(readOnly = true)
    public List<GeneratorAsset> getGenerators(Long communityId) {
        return generatorAssetRepository.findByCommunityIdOrderByNameAsc(communityId);
    }

    /** Registers a generator. Engine readings stay blank until someone records them. */
    @Transactional
    public GeneratorAsset createGenerator(Long communityId, CreateGeneratorRequest req) {
        String serial = req.serialNumber().trim();
        if (generatorAssetRepository.findByCommunityIdAndSerialNumber(communityId, serial).isPresent()) {
            throw new IllegalArgumentException("A generator with serial number " + serial + " is already registered.");
        }
        BigDecimal fuel = req.currentFuelLiters() == null ? BigDecimal.ZERO : req.currentFuelLiters();
        if (fuel.compareTo(req.fuelTankCapacityLiters()) > 0) {
            throw new IllegalArgumentException("The fuel level cannot be more than the tank holds.");
        }
        BigDecimal runHours = req.totalRunHours() == null ? BigDecimal.ZERO : req.totalRunHours();
        return generatorAssetRepository.save(GeneratorAsset.builder()
                .communityId(communityId)
                .name(req.name().trim())
                .makeModel(req.makeModel().trim())
                .serialNumber(serial)
                .capacityKva(req.capacityKva())
                .location(req.location())
                .fuelTankCapacityLiters(req.fuelTankCapacityLiters())
                .currentFuelLiters(fuel)
                .totalRunHours(runHours)
                .lastServiceHours(runHours)
                .batteryVoltage(null)
                .coolantTempCelsius(null)
                .oilPressureBar(null)
                .build());
    }

    public GeneratorAsset getGenerator(Long communityId, Long id) {
        return generatorAssetRepository.findByCommunityIdAndId(communityId, id)
                .orElseThrow(() -> new IllegalArgumentException("Generator not found with id: " + id));
    }

    @Transactional
    public GeneratorRunLog logRun(Long communityId, GeneratorRunRequest req) {
        GeneratorAsset gen = getGenerator(communityId, req.getGeneratorId());

        long seconds = Duration.between(req.getStartTime(), req.getEndTime()).getSeconds();
        BigDecimal durationHours = BigDecimal.valueOf(Math.max(seconds, 360))
                .divide(BigDecimal.valueOf(3600), 2, RoundingMode.HALF_UP);

        BigDecimal dieselConsumed = req.getStartFuelLiters().subtract(req.getEndFuelLiters());
        if (dieselConsumed.compareTo(BigDecimal.ZERO) < 0) {
            dieselConsumed = BigDecimal.ZERO;
        }

        BigDecimal efficiency = BigDecimal.ZERO;
        if (dieselConsumed.compareTo(BigDecimal.ZERO) > 0 && req.getUnitsGeneratedKwh() != null) {
            efficiency = req.getUnitsGeneratedKwh().divide(dieselConsumed, 2, RoundingMode.HALF_UP);
        }

        GeneratorRunLog runLog = GeneratorRunLog.builder()
                .generator(gen)
                .startTime(req.getStartTime())
                .endTime(req.getEndTime())
                .durationHours(durationHours)
                .startFuelLiters(req.getStartFuelLiters())
                .endFuelLiters(req.getEndFuelLiters())
                .dieselConsumedLiters(dieselConsumed)
                .unitsGeneratedKwh(req.getUnitsGeneratedKwh())
                .fuelEfficiencyKwhPerL(efficiency)
                .reason(req.getReason() != null ? req.getReason() : "GRID_OUTAGE")
                .operatorName(req.getOperatorName())
                .notes(req.getNotes())
                .build();

        GeneratorRunLog saved = generatorRunLogRepository.save(runLog);

        // Update generator total run hours and fuel level
        gen.setTotalRunHours(gen.getTotalRunHours().add(durationHours));
        gen.setCurrentFuelLiters(req.getEndFuelLiters());
        gen.setStatus("STANDBY");
        generatorAssetRepository.save(gen);

        log.info("Logged generator run: genId={}, duration={}h, consumed={}L", gen.getId(), durationHours, dieselConsumed);
        return saved;
    }

    private static final java.util.Set<String> RUN_REASONS = java.util.Set.of("GRID_OUTAGE", "SCHEDULED_TEST_RUN", "MAINTENANCE_RUN", "PEAK_SHAVING");

    /** Puts the generator on load now; the start time and fuel level are kept on the generator until it is stopped. */
    @Transactional
    public GeneratorAsset startRun(Long communityId, Long generatorId, String reason, String operatorName) {
        GeneratorAsset gen = getGenerator(communityId, generatorId);
        if (gen.getRunStartedAt() != null) throw new IllegalStateException(gen.getName() + " is already running.");
        if ("FAULT".equals(gen.getStatus()) || "MAINTENANCE".equals(gen.getStatus())) {
            throw new IllegalStateException(gen.getName() + " is marked " + gen.getStatus().toLowerCase() + " and cannot be started.");
        }
        // A standard reason code, or the operator's own words (kept to the column's 40 characters).
        String r = reason == null || reason.isBlank() ? "GRID_OUTAGE" : reason.trim();
        if (RUN_REASONS.contains(r.toUpperCase(java.util.Locale.ROOT))) r = r.toUpperCase(java.util.Locale.ROOT);
        if (r.length() > 40) r = r.substring(0, 40);
        gen.setRunStartedAt(LocalDateTime.now());
        gen.setRunStartFuelLiters(gen.getCurrentFuelLiters() == null ? BigDecimal.ZERO : gen.getCurrentFuelLiters());
        gen.setRunReason(r);
        gen.setRunOperator(operatorName == null || operatorName.isBlank() ? null : operatorName.trim());
        gen.setStatus("RUNNING");
        return generatorAssetRepository.save(gen);
    }

    /** Ends the run with the operator's readings and files it as a run log. */
    @Transactional
    public GeneratorRunLog stopRun(Long communityId, Long generatorId, BigDecimal endFuelLiters, BigDecimal unitsGeneratedKwh, String notes) {
        GeneratorAsset gen = getGenerator(communityId, generatorId);
        if (gen.getRunStartedAt() == null) throw new IllegalStateException(gen.getName() + " is not running.");
        if (endFuelLiters == null || endFuelLiters.signum() < 0) throw new IllegalArgumentException("Enter the fuel level now, in litres.");
        if (gen.getFuelTankCapacityLiters() != null && endFuelLiters.compareTo(gen.getFuelTankCapacityLiters()) > 0) {
            throw new IllegalArgumentException("That is more fuel than the tank holds.");
        }
        if (unitsGeneratedKwh == null || unitsGeneratedKwh.signum() < 0) throw new IllegalArgumentException("Enter the units generated (kWh) from the meter.");
        GeneratorRunRequest req = new GeneratorRunRequest();
        req.setGeneratorId(gen.getId());
        req.setStartTime(gen.getRunStartedAt());
        req.setEndTime(LocalDateTime.now());
        req.setStartFuelLiters(gen.getRunStartFuelLiters() == null ? endFuelLiters : gen.getRunStartFuelLiters());
        req.setEndFuelLiters(endFuelLiters);
        req.setUnitsGeneratedKwh(unitsGeneratedKwh);
        req.setReason(gen.getRunReason());
        req.setOperatorName(gen.getRunOperator());
        req.setNotes(notes);
        gen.setRunStartedAt(null);
        gen.setRunStartFuelLiters(null);
        gen.setRunReason(null);
        gen.setRunOperator(null);
        return logRun(communityId, req);
    }

    /** Operator readings: fuel, status, battery and coolant. A running generator's status changes only by stopping it. */
    @Transactional
    public GeneratorAsset updateTelemetry(Long communityId, Long generatorId, BigDecimal fuel, String status, BigDecimal battery, Integer coolant) {
        GeneratorAsset gen = getGenerator(communityId, generatorId);
        if (fuel != null) {
            if (fuel.signum() < 0 || (gen.getFuelTankCapacityLiters() != null && fuel.compareTo(gen.getFuelTankCapacityLiters()) > 0)) {
                throw new IllegalArgumentException("Fuel must be between 0 and the tank's capacity.");
            }
            gen.setCurrentFuelLiters(fuel);
        }
        if (status != null && !status.isBlank()) {
            String st = status.trim().toUpperCase(java.util.Locale.ROOT);
            if (!java.util.Set.of("STANDBY", "MAINTENANCE", "FAULT").contains(st)) {
                throw new IllegalArgumentException("Status must be standby, maintenance or fault; start a run to put it on load.");
            }
            if (gen.getRunStartedAt() != null) throw new IllegalStateException("Stop the run before changing the status.");
            gen.setStatus(st);
        }
        if (battery != null) {
            if (battery.compareTo(BigDecimal.ZERO) < 0 || battery.compareTo(BigDecimal.valueOf(30)) > 0) throw new IllegalArgumentException("Battery voltage looks wrong.");
            gen.setBatteryVoltage(battery);
        }
        if (coolant != null) {
            if (coolant < -20 || coolant > 150) throw new IllegalArgumentException("Coolant temperature looks wrong.");
            gen.setCoolantTempCelsius(coolant);
        }
        return generatorAssetRepository.save(gen);
    }

    public record Overview(int totalGenerators, int runningGenerators, int standbyGenerators, int faultGenerators,
                           BigDecimal totalFuelLiters, BigDecimal totalFuelCapacity, int fuelPercentage,
                           BigDecimal totalRunHoursMonth, BigDecimal fuelConsumedMonthLiters, BigDecimal estimatedBackupHoursRemaining) {}

    @Transactional(readOnly = true)
    public Overview overview(Long communityId) {
        List<GeneratorAsset> gens = getGenerators(communityId);
        BigDecimal fuel = BigDecimal.ZERO, cap = BigDecimal.ZERO;
        int running = 0, standby = 0, fault = 0;
        for (GeneratorAsset g : gens) {
            fuel = fuel.add(g.getCurrentFuelLiters() == null ? BigDecimal.ZERO : g.getCurrentFuelLiters());
            cap = cap.add(g.getFuelTankCapacityLiters() == null ? BigDecimal.ZERO : g.getFuelTankCapacityLiters());
            switch (g.getStatus() == null ? "STANDBY" : g.getStatus()) {
                case "RUNNING" -> running++;
                case "FAULT", "MAINTENANCE" -> fault++;
                default -> standby++;
            }
        }
        LocalDateTime monthStart = java.time.LocalDate.now().withDayOfMonth(1).atStartOfDay();
        BigDecimal hours = BigDecimal.ZERO, used = BigDecimal.ZERO;
        for (GeneratorRunLog r : generatorRunLogRepository.findByGeneratorCommunityIdOrderByStartTimeDesc(communityId)) {
            if (r.getStartTime() == null || r.getStartTime().isBefore(monthStart)) continue;
            hours = hours.add(r.getDurationHours() == null ? BigDecimal.ZERO : r.getDurationHours());
            used = used.add(r.getDieselConsumedLiters() == null ? BigDecimal.ZERO : r.getDieselConsumedLiters());
        }
        // Backup left at this month's average burn rate; unknown (zero) until there is a run to measure it.
        BigDecimal backup = hours.signum() > 0 && used.signum() > 0
                ? fuel.divide(used.divide(hours, 4, RoundingMode.HALF_UP), 1, RoundingMode.HALF_UP) : BigDecimal.ZERO;
        int pct = cap.signum() > 0 ? fuel.multiply(BigDecimal.valueOf(100)).divide(cap, 0, RoundingMode.HALF_UP).intValue() : 0;
        return new Overview(gens.size(), running, standby, fault, fuel, cap, pct, hours, used, backup);
    }

    @Transactional
    public GeneratorFuelRefill logRefill(Long communityId, GeneratorRefillRequest req) {
        GeneratorAsset gen = getGenerator(communityId, req.getGeneratorId());

        BigDecimal totalCost = req.getQuantityLiters().multiply(req.getPricePerLiter()).setScale(2, RoundingMode.HALF_UP);

        GeneratorFuelRefill refill = GeneratorFuelRefill.builder()
                .generator(gen)
                .refillDate(req.getRefillDate())
                .quantityLiters(req.getQuantityLiters())
                .pricePerLiter(req.getPricePerLiter())
                .totalCost(totalCost)
                .supplierName(req.getSupplierName())
                .billNumber(req.getBillNumber())
                .enteredBy(req.getEnteredBy())
                .build();

        GeneratorFuelRefill saved = generatorFuelRefillRepository.save(refill);

        // Increment current fuel up to tank capacity
        BigDecimal newFuel = gen.getCurrentFuelLiters().add(req.getQuantityLiters());
        if (newFuel.compareTo(gen.getFuelTankCapacityLiters()) > 0) {
            newFuel = gen.getFuelTankCapacityLiters();
        }
        gen.setCurrentFuelLiters(newFuel);
        generatorAssetRepository.save(gen);

        log.info("Logged fuel refill: genId={}, liters={}, newLevel={}", gen.getId(), req.getQuantityLiters(), newFuel);
        return saved;
    }

    @Transactional
    public GeneratorServiceRecord recordService(Long communityId, GeneratorServiceRecordRequest req) {
        GeneratorAsset gen = getGenerator(communityId, req.getGeneratorId());

        GeneratorServiceRecord record = GeneratorServiceRecord.builder()
                .generator(gen)
                .serviceType(req.getServiceType())
                .serviceDate(req.getServiceDate())
                .runHoursAtService(req.getRunHoursAtService())
                .vendorName(req.getVendorName())
                .technicianName(req.getTechnicianName())
                .cost(req.getCost() != null ? req.getCost() : BigDecimal.ZERO)
                .partsReplaced(req.getPartsReplaced())
                .notes(req.getNotes())
                .status(req.getStatus() != null ? req.getStatus() : "COMPLETED")
                .ticketId(req.getTicketId())
                .build();

        GeneratorServiceRecord saved = generatorServiceRecordRepository.save(record);

        // If completed B-Check (250h) or major C-Check, reset lastServiceHours
        if ("COMPLETED".equalsIgnoreCase(record.getStatus()) &&
                ("B_CHECK_250H".equalsIgnoreCase(record.getServiceType()) || "C_CHECK_MAJOR".equalsIgnoreCase(record.getServiceType()))) {
            gen.setLastServiceHours(req.getRunHoursAtService());
            generatorAssetRepository.save(gen);
            log.info("Reset 250h service countdown for genId={} to {} hours", gen.getId(), req.getRunHoursAtService());
        }

        return saved;
    }

    public List<GeneratorRunLog> getRunLogs(Long communityId, Long generatorId) {
        if (generatorId != null) {
            getGenerator(communityId, generatorId); // ensures community scope
            return generatorRunLogRepository.findByGeneratorIdOrderByStartTimeDesc(generatorId);
        }
        return generatorRunLogRepository.findByGeneratorCommunityIdOrderByStartTimeDesc(communityId);
    }

    public List<GeneratorServiceRecord> getServiceRecords(Long communityId, Long generatorId) {
        if (generatorId != null) {
            getGenerator(communityId, generatorId);
            return generatorServiceRecordRepository.findByGeneratorIdOrderByServiceDateDesc(generatorId);
        }
        return generatorServiceRecordRepository.findByGeneratorCommunityIdOrderByServiceDateDesc(communityId);
    }

    public List<GeneratorFuelRefill> getFuelRefills(Long communityId, Long generatorId) {
        if (generatorId != null) {
            getGenerator(communityId, generatorId);
            return generatorFuelRefillRepository.findByGeneratorIdOrderByRefillDateDesc(generatorId);
        }
        return generatorFuelRefillRepository.findByGeneratorCommunityIdOrderByRefillDateDesc(communityId);
    }

    public List<GeneratorAmcContract> getAmcContracts(Long communityId, Long generatorId) {
        if (generatorId != null) {
            getGenerator(communityId, generatorId);
            return generatorAmcContractRepository.findByGeneratorIdOrderByStartDateDesc(generatorId);
        }
        return generatorAmcContractRepository.findByGeneratorCommunityIdOrderByStartDateDesc(communityId);
    }

    public List<ServiceAlertDto> checkServiceAlerts(Long communityId, Long generatorId) {
        List<GeneratorAsset> targetGens = generatorId != null
                ? List.of(getGenerator(communityId, generatorId))
                : getGenerators(communityId);

        List<ServiceAlertDto> alerts = new ArrayList<>();
        for (GeneratorAsset gen : targetGens) {
            BigDecimal hoursSinceLastService = gen.getTotalRunHours().subtract(gen.getLastServiceHours()).setScale(1, RoundingMode.HALF_UP);
            BigDecimal interval = BigDecimal.valueOf(gen.getServiceIntervalHours());
            BigDecimal hoursRemainingOrOverdue = interval.subtract(hoursSinceLastService).setScale(1, RoundingMode.HALF_UP);
            boolean isOverdue = hoursSinceLastService.compareTo(interval) >= 0;

            String alertSeverity = "NORMAL";
            String recommended = "Standard Routine A-Check & Periodic Inspection";

            if (isOverdue) {
                alertSeverity = "OVERDUE";
                recommended = "Urgent 250h B-Check Service Required (Oil & Filter Replacement)";
            } else if (hoursRemainingOrOverdue.compareTo(BigDecimal.valueOf(30)) <= 0) {
                alertSeverity = "UPCOMING";
                recommended = "Upcoming 250h B-Check Service (within 30 operating hours)";
            }

            alerts.add(ServiceAlertDto.builder()
                    .generatorId(gen.getId())
                    .generatorName(gen.getName())
                    .hoursSinceLastService(hoursSinceLastService)
                    .intervalHours(gen.getServiceIntervalHours())
                    .hoursRemainingOrOverdue(hoursRemainingOrOverdue)
                    .isOverdue(isOverdue)
                    .alertSeverity(alertSeverity)
                    .recommendedService(recommended)
                    .build());
        }
        return alerts;
    }
}
