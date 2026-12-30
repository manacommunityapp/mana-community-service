package com.manacommunity.api.devices.adapter;

import com.manacommunity.api.devices.entity.SmartDevice;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Temporary Dev/Local sandbox smart-device adapter so SmartFi/IoT device commands
 * are testable end-to-end on develop without physical vendor hardware.
 * Never active in {@code prod}.
 */
@Slf4j
@Component
@Profile({"dev", "local"})
@Primary
public class DevSandboxSmartDeviceAdapter implements SmartDeviceApiAdapter {

    @Override
    public AdapterResult execute(SmartDevice device, String action) {
        log.info("[DEV-SIM] Simulated smart device action: deviceId={} type={} vendor={} action={}",
                device.getId(), device.getDeviceType(), device.getVendor(), action);
        return new AdapterResult("SUCCESS", null, 12);
    }
}
