package com.manacommunity.api.emergency.service;

import com.manacommunity.api.model.CommunityWhoToCall;
import com.manacommunity.api.repository.CommunityWhoToCallRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;

/** The society's own "who to call" list, emergency entries first. */
@Service
@RequiredArgsConstructor
public class EmergencyContactDirectory {

    private final CommunityWhoToCallRepository repository;

    public record Contact(Long id, String name, String role, String phone, String available) {
    }

    @Transactional(readOnly = true)
    public List<Contact> forCommunity(Long communityId) {
        return repository.findByCommunityIdAndIsActiveTrueOrderByDisplayOrderAsc(communityId).stream()
                .filter(c -> c.getPhoneNumber() != null && !c.getPhoneNumber().isBlank())
                .sorted(Comparator.comparing((CommunityWhoToCall c) -> !Boolean.TRUE.equals(c.getIsEmergency())))
                .map(c -> new Contact(c.getId(),
                        c.getContactPerson(),
                        c.getDesignation() != null && !c.getDesignation().isBlank() ? c.getDesignation() : c.getDepartment(),
                        c.getPhoneNumber(),
                        c.getAvailability() == null ? "" : c.getAvailability()))
                .toList();
    }
}
