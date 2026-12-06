package com.manacommunity.api.gate.ops;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.security.CommunityStaff;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;

/** Goods in or out through the gate: requested by a resident, approved by the office, cleared by the guard. */
@Service
@RequiredArgsConstructor
public class MaterialGatePassService {

    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final List<String> MANAGERS = List.of("SUPER_ADMIN", "ADMIN", "COMMUNITY_ADMIN", "ESTATE_MANAGER",
            "FACILITY_MANAGER", "SECURITY_HEAD");

    private final MaterialGatePassRepository passes;
    private final SecureRandom random = new SecureRandom();

    public record Request(String direction, String description, String items, String vehicleNumber,
                          String carrierName, String carrierPhone, String expectedDate) {
    }

    public static boolean isManager(AppUser user) {
        return MANAGERS.stream().anyMatch(user::hasRole);
    }

    @Transactional(readOnly = true)
    public List<MaterialGatePass> list(AppUser user) {
        Long communityId = CommunityStaff.communityOf(user);
        return CommunityStaff.is(user)
                ? passes.findByCommunityIdOrderByCreatedAtDesc(communityId)
                : passes.findByCommunityIdAndRequestedByOrderByCreatedAtDesc(communityId, user.getId());
    }

    /** A manager's own pass needs no second approval; anyone else's waits for the office. */
    @Transactional
    public MaterialGatePass request(AppUser user, Request request, LocalDate today) {
        Long communityId = CommunityStaff.communityOf(user);
        String direction = request.direction() == null ? "" : request.direction().trim().toUpperCase();
        if (!direction.equals("IN") && !direction.equals("OUT")) {
            throw new InvalidInputException("Say whether the goods are coming IN or going OUT.");
        }
        if (request.description() == null || request.description().isBlank()) {
            throw new InvalidInputException("Describe the goods.");
        }
        LocalDate date = parseDate(request.expectedDate());
        if (date.isBefore(today)) {
            throw new InvalidInputException("The date cannot be in the past.");
        }
        boolean approved = isManager(user);
        return passes.save(MaterialGatePass.builder()
                .communityId(communityId)
                .requestedBy(user.getId())
                .requestedByName(user.getFullName())
                .flatNumber(user.getFlatNo())
                .direction(direction)
                .description(request.description().trim())
                .items(blankToNull(request.items()))
                .vehicleNumber(normalisePlate(request.vehicleNumber()))
                .carrierName(blankToNull(request.carrierName()))
                .carrierPhone(blankToNull(request.carrierPhone()))
                .expectedDate(date)
                .passCode(newCode(communityId))
                .status(approved ? MaterialGatePass.Status.APPROVED : MaterialGatePass.Status.REQUESTED)
                .decidedBy(approved ? user.getFullName() : null)
                .decidedAt(approved ? LocalDateTime.now() : null)
                .createdAt(LocalDateTime.now())
                .build());
    }

    @Transactional
    public MaterialGatePass decide(AppUser manager, Long id, boolean approve, String note) {
        if (!isManager(manager)) {
            throw new UnauthorizedActionException("Only the office can approve or reject a gate pass.");
        }
        MaterialGatePass pass = inCommunity(manager, id);
        if (pass.getStatus() != MaterialGatePass.Status.REQUESTED) {
            throw new InvalidInputException("This pass is already " + pass.getStatus().name().toLowerCase() + ".");
        }
        pass.setStatus(approve ? MaterialGatePass.Status.APPROVED : MaterialGatePass.Status.REJECTED);
        pass.setDecidedBy(manager.getFullName());
        pass.setDecidedAt(LocalDateTime.now());
        pass.setDecisionNote(blankToNull(note));
        return passes.save(pass);
    }

    @Transactional
    public MaterialGatePass cancel(AppUser user, Long id) {
        MaterialGatePass pass = inCommunity(user, id);
        if (!isManager(user) && !pass.getRequestedBy().equals(user.getId())) {
            throw new UnauthorizedActionException("Only the person who asked, or the office, can cancel this pass.");
        }
        if (pass.getStatus() != MaterialGatePass.Status.REQUESTED && pass.getStatus() != MaterialGatePass.Status.APPROVED) {
            throw new InvalidInputException("This pass is already " + pass.getStatus().name().toLowerCase() + ".");
        }
        pass.setStatus(MaterialGatePass.Status.CANCELLED);
        return passes.save(pass);
    }

    @Transactional(readOnly = true)
    public MaterialGatePass lookup(AppUser guard, String code) {
        CommunityStaff.require(guard);
        return byCode(guard, code);
    }

    /** The guard lets the goods through; the pass is good for its own day only and for one passage. */
    @Transactional
    public MaterialGatePass clear(AppUser guard, String code, String gate, String note, LocalDate today) {
        CommunityStaff.require(guard);
        MaterialGatePass pass = byCode(guard, code);
        if (pass.getStatus() != MaterialGatePass.Status.APPROVED) {
            throw new InvalidInputException("This pass is " + pass.getStatus().name().toLowerCase() + ", not approved.");
        }
        if (!pass.getExpectedDate().equals(today)) {
            throw new InvalidInputException("This pass is for " + pass.getExpectedDate() + ".");
        }
        pass.setStatus(MaterialGatePass.Status.CLEARED);
        pass.setClearedBy(guard.getFullName());
        pass.setClearedAt(LocalDateTime.now());
        pass.setGate(blankToNull(gate));
        pass.setClearanceNote(blankToNull(note));
        return passes.save(pass);
    }

    private MaterialGatePass byCode(AppUser guard, String code) {
        String wanted = code == null ? "" : code.trim().toUpperCase();
        return passes.findByCommunityIdAndPassCode(CommunityStaff.communityOf(guard), wanted)
                .orElseThrow(() -> new InvalidInputException("No gate pass with this code."));
    }

    private MaterialGatePass inCommunity(AppUser user, Long id) {
        Long communityId = CommunityStaff.communityOf(user);
        return passes.findById(id)
                .filter(p -> communityId.equals(p.getCommunityId()))
                .orElseThrow(() -> new ResourceNotFoundException("MaterialGatePass", id));
    }

    private String newCode(Long communityId) {
        for (int attempt = 0; attempt < 10; attempt++) {
            StringBuilder code = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                code.append(CODE_ALPHABET.charAt(random.nextInt(CODE_ALPHABET.length())));
            }
            if (!passes.existsByCommunityIdAndPassCode(communityId, code.toString())) {
                return code.toString();
            }
        }
        throw new IllegalStateException("Could not make a unique gate pass code");
    }

    private static LocalDate parseDate(String value) {
        try {
            return LocalDate.parse(value == null ? "" : value.trim());
        } catch (DateTimeParseException e) {
            throw new InvalidInputException("Give the date as yyyy-mm-dd.");
        }
    }

    static String normalisePlate(String plate) {
        return plate == null || plate.isBlank() ? null : plate.trim().toUpperCase().replaceAll("[\\s-]", "");
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
