package com.manacommunity.platform.observability;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.junit.jupiter.api.Assertions.*;

class PlatformObservabilityProxyControllerTest {

    @Test
    @DisplayName("Rejects arbitrary/unknown PromQL metric keys and returns honest unconfigured status")
    void testMetricAllowlistAndUnconfiguredFallback() {
        PlatformObservabilityProxyController controller = new PlatformObservabilityProxyController();

        var status = controller.getStatus().getBody();
        assertNotNull(status);
        assertEquals(false, status.get("prometheusConfigured"));
        assertEquals(false, status.get("tempoConfigured"));

        var bad = controller.queryMetric("arbitrary_injection");
        assertEquals(HttpStatus.BAD_REQUEST, bad.getStatusCode());

        var ok = controller.queryMetric("up");
        assertEquals(HttpStatus.OK, ok.getStatusCode());
        assertNotNull(ok.getBody());
        assertEquals(false, ok.getBody().get("available"));
    }

    @Test
    @DisplayName("Validates traceId format strictly to prevent SSRF/path traversal")
    void testTraceIdValidation() {
        assertTrue(PlatformObservabilityProxyController.isValidTraceId("4bf92f3577b34da6a3ce929d0e0e4736"));
        assertFalse(PlatformObservabilityProxyController.isValidTraceId("../admin"));
        assertFalse(PlatformObservabilityProxyController.isValidTraceId("short"));
        assertFalse(PlatformObservabilityProxyController.isValidTraceId(null));

        PlatformObservabilityProxyController controller = new PlatformObservabilityProxyController();
        assertEquals(HttpStatus.BAD_REQUEST, controller.getTrace("../../secret").getStatusCode());
    }
}
