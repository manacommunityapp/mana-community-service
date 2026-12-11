package com.manacommunity.api.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import com.manacommunity.api.dto.EventDepartmentDto;
import com.manacommunity.api.service.EventDepartmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import com.manacommunity.api.user.security.UserPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;

@RestController
@RequestMapping("/api/events/departments")
@RequiredArgsConstructor
public class EventDepartmentController {

    private final EventDepartmentService service;

    @GetMapping
    public ResponseEntity<List<EventDepartmentDto>> list(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long eventId) {
        Long communityId = principal.getCommunityId();
        return ResponseEntity.ok(service.list(communityId, eventId));
    }

    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','EVENT_ADMIN','EVENTS_ADMIN') or hasAuthority('Create Event')")
    @PostMapping
    public ResponseEntity<EventDepartmentDto> create(@RequestBody EventDepartmentDto dto) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.save(dto));
    }

    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','EVENT_ADMIN','EVENTS_ADMIN') or hasAuthority('Create Event')")
    @PutMapping("/{id}")
    public ResponseEntity<EventDepartmentDto> update(
            @PathVariable Long id,
            @RequestBody EventDepartmentDto dto) {
        dto.setId(id);
        return ResponseEntity.ok(service.save(dto));
    }

    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','EVENT_ADMIN','EVENTS_ADMIN') or hasAuthority('Create Event')")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }
}
