package com.manacommunity.api.iot.metering;

import com.manacommunity.api.cfbos.invoice.entity.CfbosInvoice;
import com.manacommunity.api.cfbos.invoice.entity.CfbosInvoiceLine;
import com.manacommunity.api.cfbos.invoice.enums.InvoiceStatus;
import com.manacommunity.api.cfbos.invoice.enums.InvoiceType;
import com.manacommunity.api.cfbos.invoice.repository.CfbosInvoiceRepository;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.iot.metering.MeteringEnums.*;
import com.manacommunity.api.iot.metering.dto.MeteringDtos.*;
import com.manacommunity.api.iot.metering.engine.MeterPulseIngestionEngine;
import com.manacommunity.api.iot.metering.engine.UtilityTierSlabEngine;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.resident.repository.CommunityFlatRepository;
import com.manacommunity.api.resident.repository.FlatMembershipRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class SmartMeterServiceImpl implements SmartMeterService {

    private final SmartMeterRepository meterRepository;
    private final MeterTelemetryReadingRepository readingRepository;
    private final MeterBillingCycleSummaryRepository summaryRepository;
    private final CommunityRepository communityRepository;
    private final MeterPulseIngestionEngine ingestionEngine;
    private final UtilityTierSlabEngine slabEngine;
    private final SimpMessagingTemplate messagingTemplate;

    @Autowired(required = false)
    private CfbosInvoiceRepository cfbosInvoiceRepository;

    @Autowired(required = false)
    private CommunityFlatRepository communityFlatRepository;

    @Autowired(required = false)
    private FlatMembershipRepository flatMembershipRepository;

    @Autowired(required = false)
    private com.manacommunity.platform.websocket.ClusterStompRedisPublisher stompRedisPublisher;

    @Override
    @Transactional
    public SmartMeterDto registerMeter(RegisterMeterRequest request) {
        Community community = communityRepository.findById(request.getCommunityId())
                .orElseThrow(() -> new ResourceNotFoundException("Community", request.getCommunityId()));

        SmartMeter meter = SmartMeter.builder()
                .meterSerialNumber(request.getMeterSerialNumber())
                .meterType(request.getMeterType())
                .community(community)
                .unitNumber(request.getUnitNumber())
                .blockName(request.getBlockName())
                .protocol(request.getProtocol() != null ? request.getProtocol() : MeterProtocol.MQTT)
                .pulseMultiplier(request.getPulseMultiplier() != null ? request.getPulseMultiplier() : BigDecimal.ONE)
                .ipAddress(request.getIpAddress())
                .mqttTopic(request.getMqttTopic())
                .build();

        SmartMeter saved = meterRepository.save(meter);
        return mapToDto(saved);
    }

    @Override
    @Transactional
    public IngestTelemetryResult ingestTelemetry(IngestTelemetryRequest request) {
        SmartMeter meter = meterRepository.findByMeterSerialNumber(request.getMeterSerialNumber())
                .orElseThrow(() -> new IllegalArgumentException("Smart meter not registered: " + request.getMeterSerialNumber()));

        var analysis = ingestionEngine.processPulse(
                meter,
                request.getPulseCount(),
                request.getInstantaneousFlow(),
                request.getTamperFlag()
        );

        MeterTelemetryReading reading = MeterTelemetryReading.builder()
                .meter(meter)
                .timestamp(LocalDateTime.now())
                .rawPulseCount(request.getPulseCount())
                .cumulativeConsumption(analysis.newCumulativeReading())
                .deltaConsumption(analysis.deltaConsumed())
                .instantaneousFlow(request.getInstantaneousFlow())
                .voltage(request.getVoltage())
                .current(request.getCurrent())
                .powerFactor(request.getPowerFactor())
                .tamperFlag(analysis.status() == MeterStatus.TAMPERED)
                .signalRssi(request.getSignalRssi())
                .rawPayloadJson(request.getRawPayloadJson())
                .build();

        readingRepository.save(reading);

        // Update smart meter state
        meter.setLastReading(analysis.newCumulativeReading());
        meter.setLastPulseCount(request.getPulseCount());
        meter.setLastTelemetryTime(LocalDateTime.now());
        meter.setStatus(analysis.status());
        meter.setLeakDetected(analysis.leakFlag());
        if (request.getBatteryLevel() != null) {
            meter.setBatteryLevel(request.getBatteryLevel());
        }
        meterRepository.save(meter);

        // Broadcast real-time telemetry update over WebSocket
        String meteringDest = "/topic/community/" + meter.getCommunity().getId() + "/metering";
        Map<String, Object> meteringPayload = Map.of(
                "meterSerial", meter.getMeterSerialNumber(),
                "unitNumber", meter.getUnitNumber() != null ? meter.getUnitNumber() : "",
                "type", meter.getMeterType().name(),
                "lastReading", meter.getLastReading(),
                "delta", analysis.deltaConsumed(),
                "status", meter.getStatus().name(),
                "leak", meter.getLeakDetected()
        );
        if (stompRedisPublisher != null) {
            stompRedisPublisher.publishTopic(meteringDest, meteringPayload);
        } else {
            messagingTemplate.convertAndSend(meteringDest, (Object) meteringPayload);
        }

        return IngestTelemetryResult.builder()
                .meterSerialNumber(meter.getMeterSerialNumber())
                .meterType(meter.getMeterType())
                .deltaConsumed(analysis.deltaConsumed())
                .cumulativeReading(analysis.newCumulativeReading())
                .anomalyDetected(analysis.anomalyDetected())
                .alertMessage(analysis.alertMessage())
                .status(analysis.status())
                .build();
    }

    @Override
    @Transactional
    public List<IngestTelemetryResult> ingestBatch(ModbusTelemetryBatchRequest request) {
        List<IngestTelemetryResult> results = new ArrayList<>();
        if (request.getReadings() != null) {
            for (IngestTelemetryRequest r : request.getReadings()) {
                results.add(ingestTelemetry(r));
            }
        }
        return results;
    }

    @Override
    @Transactional(readOnly = true)
    public List<SmartMeterDto> getMetersForCommunity(Long communityId) {
        return meterRepository.findByCommunityId(communityId).stream()
                .map(this::mapToDto)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public Page<MeterTelemetryReading> getReadingsForMeter(Long meterId, Pageable pageable) {
        return readingRepository.findByMeterIdOrderByTimestampDesc(meterId, pageable);
    }

    @Override
    @Transactional
    public MeterBillingCycleDto closeMonthlyBillingCycle(Long meterId, String billingMonth) {
        SmartMeter meter = meterRepository.findById(meterId)
                .orElseThrow(() -> new ResourceNotFoundException("SmartMeter", meterId));

        MeterBillingCycleSummary summary = summaryRepository.findByMeterIdAndBillingMonth(meterId, billingMonth)
                .orElseGet(() -> MeterBillingCycleSummary.builder()
                        .meter(meter)
                        .community(meter.getCommunity())
                        .unitNumber(meter.getUnitNumber())
                        .meterType(meter.getMeterType())
                        .billingMonth(billingMonth)
                        .startReading(meter.getLastReading()) // Fallback start
                        .endReading(meter.getLastReading())
                        .totalUnitsConsumed(BigDecimal.ZERO)
                        .slabAmount(BigDecimal.ZERO)
                        .build());

        BigDecimal totalUnits = meter.getLastReading().subtract(summary.getStartReading()).max(BigDecimal.ZERO);
        BigDecimal slabAmount = slabEngine.calculateSlabAmount(meter.getMeterType(), totalUnits);

        summary.setEndReading(meter.getLastReading());
        summary.setTotalUnitsConsumed(totalUnits);
        summary.setSlabAmount(slabAmount);
        summary.setBillingStatus(MeterBillingStatus.PENDING_SYNC);

        MeterBillingCycleSummary saved = summaryRepository.save(summary);
        return mapToSummaryDto(saved);
    }

    @Override
    @Transactional
    public List<MeterBillingCycleDto> syncMonthlyBillingToCfbos(Long communityId, String billingMonth) {
        List<MeterBillingCycleSummary> summaries = summaryRepository.findByCommunityIdAndBillingMonth(communityId, billingMonth);
        List<MeterBillingCycleDto> dtos = new ArrayList<>();

        for (MeterBillingCycleSummary s : summaries) {
            if (s.getBillingStatus() == MeterBillingStatus.BILLED_IN_CFBOS && s.getCfbosInvoiceId() != null) {
                dtos.add(mapToSummaryDto(s));
                continue;
            }
            if (cfbosInvoiceRepository != null && s.getSlabAmount() != null && s.getSlabAmount().compareTo(BigDecimal.ZERO) > 0) {
                BigDecimal amount = s.getSlabAmount().setScale(2, RoundingMode.HALF_UP);
                Long propertyId = null;
                Long residentId = null;
                if (communityFlatRepository != null && s.getUnitNumber() != null) {
                    var matchingFlat = communityFlatRepository.findByCommunityId(communityId).stream()
                            .filter(f -> s.getUnitNumber().equalsIgnoreCase(f.getFlatNumber()))
                            .findFirst()
                            .orElse(null);
                    if (matchingFlat != null) {
                        propertyId = matchingFlat.getId();
                        if (flatMembershipRepository != null) {
                            residentId = flatMembershipRepository.findByFlatIdAndIsPrimaryResidentTrue(matchingFlat.getId())
                                    .map(fm -> fm.getUser() != null ? fm.getUser().getId() : null)
                                    .orElse(null);
                        }
                    }
                }
                String invoiceNumber = "UTL-" + communityId + "-" + billingMonth.replace("-", "") + "-" + s.getId();
                CfbosInvoice invoice = CfbosInvoice.builder()
                        .invoiceNumber(invoiceNumber)
                        .invoiceDate(LocalDate.now())
                        .dueDate(LocalDate.now().plusDays(15))
                        .communityId(communityId)
                        .propertyId(propertyId)
                        .residentId(residentId)
                        .sourceModule("SMART_METERING")
                        .sourceReferenceType("METER_BILLING_CYCLE")
                        .sourceReferenceId(s.getId())
                        .invoiceType(InvoiceType.UTILITY)
                        .status(InvoiceStatus.ISSUED)
                        .subtotal(amount)
                        .taxableAmount(amount)
                        .totalAmount(amount)
                        .balanceDue(amount)
                        .notes("Utility meter billing for unit " + s.getUnitNumber() + " (" + s.getMeterType() + ", " + billingMonth + ")")
                        .lines(new ArrayList<>())
                        .build();
                invoice.getLines().add(CfbosInvoiceLine.builder()
                        .invoice(invoice)
                        .description(s.getMeterType() + " consumption (" + s.getTotalUnitsConsumed() + " units) - Unit " + s.getUnitNumber())
                        .hsnSacCode("2716")
                        .quantity(s.getTotalUnitsConsumed() != null ? s.getTotalUnitsConsumed() : BigDecimal.ONE)
                        .rate(s.getTotalUnitsConsumed() != null && s.getTotalUnitsConsumed().compareTo(BigDecimal.ZERO) > 0
                                ? amount.divide(s.getTotalUnitsConsumed(), 2, RoundingMode.HALF_UP)
                                : amount)
                        .amount(amount)
                        .taxableAmount(amount)
                        .totalAmount(amount)
                        .lineOrder(1)
                        .build());
                CfbosInvoice savedInv = cfbosInvoiceRepository.save(invoice);
                s.setCfbosInvoiceId(savedInv.getId());
            } else if (cfbosInvoiceRepository == null) {
                throw new IllegalStateException("CFBOS invoice repository is required for smart-meter billing sync.");
            }
            s.setBillingStatus(MeterBillingStatus.BILLED_IN_CFBOS);
            summaryRepository.save(s);
            dtos.add(mapToSummaryDto(s));
        }

        log.info("Synced {} meter utility charges into CFBOS for month {}", summaries.size(), billingMonth);
        return dtos;
    }

    @Override
    @Transactional(readOnly = true)
    public List<UtilityConsumptionSummaryDto> getConsumptionSummary(Long communityId, LocalDate from, LocalDate to) {
        LocalDate effectiveFrom = from != null ? from : LocalDate.now().withDayOfMonth(1);
        LocalDate effectiveTo = to != null ? to : LocalDate.now();
        LocalDateTime start = effectiveFrom.atStartOfDay();
        LocalDateTime end = effectiveTo.plusDays(1).atStartOfDay().minusNanos(1);

        List<SmartMeter> meters = meterRepository.findByCommunityId(communityId);
        Map<MeterType, List<SmartMeter>> byType = meters.stream()
                .collect(Collectors.groupingBy(SmartMeter::getMeterType));

        List<UtilityConsumptionSummaryDto> summaries = new ArrayList<>();
        for (Map.Entry<MeterType, List<SmartMeter>> entry : byType.entrySet()) {
            BigDecimal totalUnits = BigDecimal.ZERO;
            long readingCount = 0L;
            for (SmartMeter meter : entry.getValue()) {
                List<MeterTelemetryReading> readings = readingRepository
                        .findByMeterIdAndTimestampBetweenOrderByTimestampAsc(meter.getId(), start, end);
                readingCount += readings.size();
                for (MeterTelemetryReading r : readings) {
                    if (r.getDeltaConsumption() != null) {
                        totalUnits = totalUnits.add(r.getDeltaConsumption());
                    }
                }
            }
            summaries.add(UtilityConsumptionSummaryDto.builder()
                    .meterType(entry.getKey())
                    .totalUnits(totalUnits)
                    .readingCount(readingCount)
                    .meterCount(entry.getValue().size())
                    .build());
        }
        return summaries;
    }

    @Override
    @Transactional(readOnly = true)
    public Long resolveMeterCommunityId(Long meterId) {
        SmartMeter meter = meterRepository.findById(meterId)
                .orElseThrow(() -> new ResourceNotFoundException("SmartMeter", meterId));
        return meter.getCommunity() != null ? meter.getCommunity().getId() : null;
    }

    @Override
    @Transactional(readOnly = true)
    public Long resolveMeterCommunityIdBySerial(String meterSerialNumber) {
        SmartMeter meter = meterRepository.findByMeterSerialNumber(meterSerialNumber)
                .orElseThrow(() -> new ResourceNotFoundException("SmartMeter", meterSerialNumber));
        return meter.getCommunity() != null ? meter.getCommunity().getId() : null;
    }

    private SmartMeterDto mapToDto(SmartMeter meter) {
        return SmartMeterDto.builder()
                .id(meter.getId())
                .meterSerialNumber(meter.getMeterSerialNumber())
                .meterType(meter.getMeterType())
                .communityId(meter.getCommunity().getId())
                .unitNumber(meter.getUnitNumber())
                .blockName(meter.getBlockName())
                .protocol(meter.getProtocol())
                .pulseMultiplier(meter.getPulseMultiplier())
                .lastReading(meter.getLastReading())
                .lastTelemetryTime(meter.getLastTelemetryTime())
                .status(meter.getStatus())
                .batteryLevel(meter.getBatteryLevel())
                .leakDetected(Boolean.TRUE.equals(meter.getLeakDetected()))
                .build();
    }

    private MeterBillingCycleDto mapToSummaryDto(MeterBillingCycleSummary s) {
        return MeterBillingCycleDto.builder()
                .id(s.getId())
                .meterId(s.getMeter().getId())
                .meterSerialNumber(s.getMeter().getMeterSerialNumber())
                .unitNumber(s.getUnitNumber())
                .meterType(s.getMeterType())
                .billingMonth(s.getBillingMonth())
                .startReading(s.getStartReading())
                .endReading(s.getEndReading())
                .totalUnitsConsumed(s.getTotalUnitsConsumed())
                .slabAmount(s.getSlabAmount())
                .cfbosInvoiceId(s.getCfbosInvoiceId())
                .billingStatus(s.getBillingStatus())
                .build();
    }
}
