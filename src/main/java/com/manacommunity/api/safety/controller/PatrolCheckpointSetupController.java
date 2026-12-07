package com.manacommunity.api.safety.controller;

import com.manacommunity.api.safety.dto.PatrolCheckpointResponse;
import com.manacommunity.api.safety.model.PatrolCheckpoint;
import com.manacommunity.api.safety.service.PatrolCheckpointSetupService;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/safety/patrol/checkpoint-setup")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class PatrolCheckpointSetupController {

    private final PatrolCheckpointSetupService service;
    private final LoggedInUserService loggedInUserService;

    @GetMapping
    public List<PatrolCheckpointResponse> list(@AuthenticationPrincipal UserPrincipal principal) {
        return service.list(loggedInUserService.resolve(principal)).stream().map(PatrolCheckpointSetupController::view).toList();
    }

    @PostMapping
    public ResponseEntity<PatrolCheckpointResponse> create(@RequestBody PatrolCheckpointSetupService.Input input,
                                                           @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED).body(view(service.create(loggedInUserService.resolve(principal), input)));
    }

    @PutMapping("/{id}")
    public PatrolCheckpointResponse update(@PathVariable Long id, @RequestBody PatrolCheckpointSetupService.Input input,
                                           @AuthenticationPrincipal UserPrincipal principal) {
        return view(service.update(loggedInUserService.resolve(principal), id, input));
    }

    /** The checkpoint's tag as a QR image, ready to print and fix at the post. */
    @GetMapping(value = "/{id}/label", produces = org.springframework.http.MediaType.IMAGE_PNG_VALUE)
    public byte[] label(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        PatrolCheckpoint checkpoint = service.list(loggedInUserService.resolve(principal)).stream()
                .filter(c -> c.getId().equals(id)).findFirst()
                .orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("Checkpoint", "id", String.valueOf(id)));
        return com.manacommunity.api.finance.service.UpiQr.png(checkpoint.getQrCode(), 480);
    }

    @PostMapping("/{id}/new-tag")
    public PatrolCheckpointResponse renewTag(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        return view(service.renewTag(loggedInUserService.resolve(principal), id));
    }

    private static PatrolCheckpointResponse view(PatrolCheckpoint c) {
        PatrolCheckpointResponse r = new PatrolCheckpointResponse();
        r.setId(c.getId());
        r.setName(c.getName());
        r.setLocation(c.getLocation());
        r.setQrCode(c.getQrCode());
        r.setSequenceOrder(c.getSequenceOrder());
        r.setActive(c.getActive());
        r.setCreatedAt(c.getCreatedAt());
        return r;
    }
}
