package com.manacommunity.api.devices.adapter;

import com.manacommunity.api.devices.entity.SmartDevice;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@Profile("!dev & !local")
@Primary  // override with a real vendor bean (HikvisionAdapter, GodrejAdapter, etc.)
public class StubSmartDeviceApiAdapter implements SmartDeviceApiAdapter {

    @Override
    public AdapterResult execute(SmartDevice device, String action) {
        log.warn("No vendor adapter configured; refusing device action: deviceId={} type={} vendor={} action={}",
                device.getId(), device.getDeviceType(), device.getVendor(), action);
        return new AdapterResult("FAILED", "No vendor adapter is configured for this device", 0);
    }
}
