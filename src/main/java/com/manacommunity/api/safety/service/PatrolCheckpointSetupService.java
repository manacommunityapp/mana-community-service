package com.manacommunity.api.safety.service;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.gate.ops.MaterialGatePassService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.safety.model.PatrolCheckpoint;
import com.manacommunity.api.safety.repository.PatrolCheckpointRepository;
import com.manacommunity.api.security.CommunityStaff;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.Comparator;
import java.util.List;

/** The office sets up the checkpoints a patrol visits; each gets a code to print as a QR label or write to an NFC tag. */
@Service
@RequiredArgsConstructor
public class PatrolCheckpointSetupService {

    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private final PatrolCheckpointRepository checkpoints;
    private final CommunityRepository communities;
    private final SecureRandom random = new SecureRandom();

    public record Input(String name, String location, Integer sequenceOrder, Boolean active) {
    }

    @Transactional(readOnly = true)
    public List<PatrolCheckpoint> list(AppUser manager) {
        return checkpoints.findByCommunityIdOrderBySequenceOrderAsc(communityOf(manager));
    }

    @Transactional
    public PatrolCheckpoint create(AppUser manager, Input input) {
        Long communityId = communityOf(manager);
        if (input.name() == null || input.name().isBlank()) {
            throw new InvalidInputException("Give the checkpoint a name.");
        }
        Community community = communities.findById(communityId)
                .orElseThrow(() -> new ResourceNotFoundException("Community", communityId));
        int next = checkpoints.findByCommunityIdOrderBySequenceOrderAsc(communityId).stream()
                .map(PatrolCheckpoint::getSequenceOrder).filter(java.util.Objects::nonNull)
                .max(Comparator.naturalOrder()).orElse(0) + 1;
        return checkpoints.save(PatrolCheckpoint.builder()
                .community(community)
                .name(input.name().trim())
                .location(blank(input.location()))
                .sequenceOrder(input.sequenceOrder() != null ? input.sequenceOrder() : next)
                .qrCode(newTag(communityId))
                .active(input.active() == null || input.active())
                .build());
    }

    @Transactional
    public PatrolCheckpoint update(AppUser manager, Long id, Input input) {
        PatrolCheckpoint checkpoint = owned(manager, id);
        if (input.name() != null && !input.name().isBlank()) {
            checkpoint.setName(input.name().trim());
        }
        if (input.location() != null) {
            checkpoint.setLocation(blank(input.location()));
        }
        if (input.sequenceOrder() != null) {
            checkpoint.setSequenceOrder(input.sequenceOrder());
        }
        if (input.active() != null) {
            checkpoint.setActive(input.active());
        }
        return checkpoints.save(checkpoint);
    }

    /** A new code makes every label printed with the old one useless. */
    @Transactional
    public PatrolCheckpoint renewTag(AppUser manager, Long id) {
        PatrolCheckpoint checkpoint = owned(manager, id);
        checkpoint.setQrCode(newTag(checkpoint.getCommunity().getId()));
        return checkpoints.save(checkpoint);
    }

    private PatrolCheckpoint owned(AppUser manager, Long id) {
        Long communityId = communityOf(manager);
        return checkpoints.findById(id)
                .filter(c -> c.getCommunity() != null && communityId.equals(c.getCommunity().getId()))
                .orElseThrow(() -> new ResourceNotFoundException("PatrolCheckpoint", id));
    }

    private Long communityOf(AppUser manager) {
        if (!MaterialGatePassService.isManager(manager)) {
            throw new UnauthorizedActionException("Only the office can set up patrol checkpoints.");
        }
        return CommunityStaff.communityOf(manager);
    }

    private String newTag(Long communityId) {
        for (int attempt = 0; attempt < 10; attempt++) {
            StringBuilder code = new StringBuilder("PTL-");
            for (int i = 0; i < 10; i++) {
                code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
            }
            if (!checkpoints.existsByCommunityIdAndQrCode(communityId, code.toString())) {
                return code.toString();
            }
        }
        throw new IllegalStateException("Could not make a unique checkpoint tag");
    }

    private static String blank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
