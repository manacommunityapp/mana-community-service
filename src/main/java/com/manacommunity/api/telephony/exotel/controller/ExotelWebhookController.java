package com.manacommunity.api.telephony.exotel.controller;

import com.manacommunity.api.telephony.exotel.entity.ExotelCallSession;
import com.manacommunity.api.telephony.exotel.service.ExotelTelephonyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/integrations/exotel")
@RequiredArgsConstructor
@Tag(name = "Exotel Telephony Integration", description = "Click-to-call masking, gate IVR bridge, and Exotel callback ingestion")
public class ExotelWebhookController {

    private final ExotelTelephonyService exotelService;

    @PostMapping("/calls/connect")
    @Operation(summary = "Initiate masked Exotel IVR bridge call with circuit-broken failover")
    public ResponseEntity<ExotelCallSession> initiateCall(@RequestBody Map<String, Object> body) {
        Long communityId = body.containsKey("communityId") && body.get("communityId") != null
                ? Long.valueOf(body.get("communityId").toString()) : null;
        Long flatId = body.containsKey("flatId") && body.get("flatId") != null
                ? Long.valueOf(body.get("flatId").toString()) : null;
        String from = String.valueOf(body.getOrDefault("fromNumber", ""));
        String to = String.valueOf(body.getOrDefault("toNumber", ""));
        String virtualNum = body.containsKey("virtualNumber") && body.get("virtualNumber") != null
                ? body.get("virtualNumber").toString() : null;
        return ResponseEntity.ok(exotelService.initiateMaskedBridgeCall(communityId, flatId, from, to, virtualNum));
    }

    @PostMapping("/webhook/status")
    @Operation(summary = "Receive Exotel passthru/status callback idempotently by CallSid")
    public ResponseEntity<?> handleStatusCallback(
            @RequestHeader(value = "X-Exotel-Token", required = false) String token,
            @RequestParam Map<String, String> params,
            @RequestBody(required = false) String rawPayload) {
        if (!exotelService.verifyWebhookToken(token)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Invalid X-Exotel-Token"));
        }
        return ResponseEntity.ok(exotelService.handleStatusCallback(params, rawPayload));
    }

    @GetMapping("/calls")
    public ResponseEntity<List<ExotelCallSession>> listCalls(@RequestParam Long communityId) {
        return ResponseEntity.ok(exotelService.listCommunityCalls(communityId));
    }
}
