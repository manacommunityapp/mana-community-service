package com.manacommunity.api.unit.service;

import com.manacommunity.api.dto.GeneratorDtos.CreateGeneratorRequest;
import com.manacommunity.api.dto.WaterDtos.CreatePumpRequest;
import com.manacommunity.api.dto.WaterDtos.CreateTankRequest;
import com.manacommunity.api.model.GeneratorAsset;
import com.manacommunity.api.model.WaterPump;
import com.manacommunity.api.model.WaterStorageTank;
import com.manacommunity.api.repository.*;
import com.manacommunity.api.service.GeneratorMaintenanceService;
import com.manacommunity.api.service.WaterMaintenanceService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("Generators, tanks and pumps exist only when someone registers them")
class EquipmentRegistrationTest {

    private final GeneratorAssetRepository generators = mock(GeneratorAssetRepository.class);
    private final GeneratorAmcContractRepository contracts = mock(GeneratorAmcContractRepository.class);
    private final GeneratorMaintenanceService generatorService = new GeneratorMaintenanceService(generators,
            mock(GeneratorRunLogRepository.class), mock(GeneratorServiceRecordRepository.class),
            mock(GeneratorFuelRefillRepository.class), contracts);

    private final WaterStorageTankRepository tanks = mock(WaterStorageTankRepository.class);
    private final WaterPumpRepository pumps = mock(WaterPumpRepository.class);
    private final WaterMaintenanceService waterService = new WaterMaintenanceService(tanks,
            mock(WaterTankerDeliveryRepository.class), pumps, mock(WaterPumpRunLogRepository.class),
            mock(WaterTreatmentLogRepository.class), mock(WaterQualityTestRepository.class),
            mock(TankCleaningScheduleRepository.class));

    @Test
    @DisplayName("Opening the pages of a community without equipment shows nothing and saves nothing")
    void readingCreatesNothing() {
        assertThat(generatorService.getGenerators(7L)).isEmpty();
        assertThat(generatorService.checkServiceAlerts(7L, null)).isEmpty();
        assertThat(generatorService.overview(7L).fuelPercentage()).isZero();
        assertThat(waterService.getStorageTanks(7L)).isEmpty();
        assertThat(waterService.getPumps(7L)).isEmpty();
        assertThat(waterService.getOverviewSummary(7L).getTotalPumpsCount()).isZero();

        verify(generators, never()).save(any());
        verify(contracts, never()).save(any());
        verify(tanks, never()).save(any());
        verify(tanks, never()).saveAll(any());
        verify(pumps, never()).save(any());
        verify(pumps, never()).saveAll(any());
    }

    @Test
    @DisplayName("A community without tanks is not warned about low water, one with an almost empty tank is")
    void lowStorageNeedsATank() {
        assertThat(waterService.getOverviewSummary(7L).getLowStorageAlert()).isFalse();

        when(tanks.findByCommunityIdOrderByNameAsc(7L)).thenReturn(List.of(WaterStorageTank.builder()
                .capacityLiters(new BigDecimal("1000")).currentLevelLiters(new BigDecimal("100")).build()));
        assertThat(waterService.getOverviewSummary(7L).getLowStorageAlert()).isTrue();
    }

    @Test
    @DisplayName("A registered generator belongs to the community and has no invented engine readings")
    void registersGenerator() {
        when(generators.save(any())).thenAnswer(i -> i.getArgument(0));
        GeneratorAsset saved = generatorService.createGenerator(7L, new CreateGeneratorRequest(" DG 1 ", "Cummins", " SN-1 ",
                250, null, new BigDecimal("500"), null, new BigDecimal("120")));
        assertThat(saved.getCommunityId()).isEqualTo(7L);
        assertThat(saved.getName()).isEqualTo("DG 1");
        assertThat(saved.getSerialNumber()).isEqualTo("SN-1");
        assertThat(saved.getCurrentFuelLiters()).isZero();
        assertThat(saved.getLastServiceHours()).isEqualByComparingTo("120");
        assertThat(saved.getBatteryVoltage()).isNull();
        assertThat(saved.getCoolantTempCelsius()).isNull();
        assertThat(saved.getOilPressureBar()).isNull();
    }

    @Test
    @DisplayName("A generator with a known serial number or more fuel than its tank holds is refused")
    void refusesBadGenerator() {
        assertThatThrownBy(() -> generatorService.createGenerator(7L, new CreateGeneratorRequest("DG", "M", "SN", 10, null,
                new BigDecimal("100"), new BigDecimal("101"), null))).isInstanceOf(IllegalArgumentException.class);
        when(generators.findByCommunityIdAndSerialNumber(7L, "SN")).thenReturn(Optional.of(new GeneratorAsset()));
        assertThatThrownBy(() -> generatorService.createGenerator(7L, new CreateGeneratorRequest("DG", "M", "SN", 10, null,
                new BigDecimal("100"), null, null))).hasMessageContaining("already registered");
        verify(generators, never()).save(any());
    }

    @Test
    @DisplayName("A registered tank starts without a sensor, and impossible levels are refused")
    void registersTank() {
        when(tanks.save(any())).thenAnswer(i -> i.getArgument(0));
        WaterStorageTank saved = waterService.createStorageTank(7L,
                new CreateTankRequest("Sump", "UG_RAW", null, new BigDecimal("1000"), new BigDecimal("400"), null));
        assertThat(saved.getCommunityId()).isEqualTo(7L);
        assertThat(saved.getSensorStatus()).isEqualTo("OFFLINE");
        assertThat(saved.getLastTelemetryTime()).isNull();
        assertThat(saved.getLowLevelThresholdLiters()).isEqualByComparingTo("200");

        assertThatThrownBy(() -> waterService.createStorageTank(7L, new CreateTankRequest("Sump", "UG_RAW", null,
                new BigDecimal("1000"), new BigDecimal("1001"), null))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> waterService.createStorageTank(7L, new CreateTankRequest("Sump", "UG_RAW", null,
                new BigDecimal("1000"), null, new BigDecimal("1001")))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("A registered pump is on standby and its condition is left blank")
    void registersPump() {
        when(pumps.save(any())).thenAnswer(i -> i.getArgument(0));
        WaterPump saved = waterService.createPump(7L, new CreatePumpRequest("Pump 1", "TRANSFER_PUMP", null, new BigDecimal("7.5"), null));
        assertThat(saved.getCommunityId()).isEqualTo(7L);
        assertThat(saved.getStatus()).isEqualTo("STANDBY");
        assertThat(saved.getMotorHealthRating()).isNull();
    }
}
