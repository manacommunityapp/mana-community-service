package com.manacommunity.api.sports.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.security.AuditAction;
import com.manacommunity.api.security.AuditModule;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.sports.dto.SportsAuctionTeamContactResponse;
import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.sports.model.SportsEvent;
import com.manacommunity.api.sports.model.SportsEventRegistration;
import com.manacommunity.api.sports.repository.SportsAuctionTeamRepository;
import com.manacommunity.api.sports.repository.SportsEventRegistrationRepository;
import com.manacommunity.api.sports.util.SportsFormatUtils;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.model.FamilyMember;
import com.manacommunity.api.user.repository.FamilyMemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Names, flats and contact numbers of a team, captain first.
 *
 * <p>The number given at registration for the event wins. Without one, the account holder's own
 * number is used for their own entry, and a family member's number for theirs, falling back to the
 * account holder as the household contact.
 */
@Service
@RequiredArgsConstructor
public class SportsAuctionTeamContactService {

    private final SportsAuctionTeamRepository teamRepo;
    private final SportsEventRegistrationRepository registrationRepo;
    private final FamilyMemberRepository familyMemberRepo;
    private final AuditService auditService;

    @Transactional
    public List<SportsAuctionTeamContactResponse> contacts(Long teamId) {
        SportsAuctionTeam team = teamRepo.findByIdWithPlayers(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("SportsAuctionTeam", teamId));
        SportsEvent event = team.getConfig() != null ? team.getConfig().getEvent() : null;
        List<SportsEventRegistration> registrations = event == null ? List.of()
                : registrationRepo.findByEventIdAndStatus(event.getId(),
                        SportsEventRegistration.RegistrationStatus.CONFIRMED);

        List<SportsAuctionTeamContactResponse> rows = new ArrayList<>();
        AppUser captain = team.getCaptainUser() != null ? team.getCaptainUser() : team.getOwnerUser();
        if (captain != null) {
            rows.add(contact(null, captain.getFullName(), captain, registrations, true));
        }
        if (team.getPlayers() != null) {
            team.getPlayers().stream()
                    .filter(p -> p.getStatus() == SportsAuctionPlayer.PlayerStatus.SOLD)
                    .sorted(Comparator.comparing(SportsAuctionPlayer::getPlayerName, String.CASE_INSENSITIVE_ORDER))
                    .forEach(p -> rows.add(contact(p.getId(), p.getPlayerName(), p.getUser(), registrations, false)));
        }

        auditService.record(AuditAction.EXPORT_PERSONAL_DATA, AuditModule.AUCTION,
                "SportsAuctionTeam", String.valueOf(teamId), null,
                "team contacts exported: " + rows.size() + " people");
        return rows;
    }

    private SportsAuctionTeamContactResponse contact(Long playerId, String name, AppUser user,
                                                     List<SportsEventRegistration> registrations, boolean captain) {
        SportsEventRegistration registration = registrationFor(name, user, registrations);
        // A player added by hand or from a file has no account; the registration supplies it.
        if (user == null && registration != null) user = registration.getUser();

        String flat = registration != null ? registration.getFlatNumber() : null;
        String phone = registration != null ? registration.getPhone() : null;
        if (user != null) {
            if (isBlank(flat)) flat = user.getFlatNo();
            if (isBlank(phone) && !sameName(user.getFullName(), name)) {
                phone = familyMemberRepo.findByUserIdAndNameIgnoreCase(user.getId(), name.trim()).stream()
                        .map(FamilyMember::getPhone)
                        .filter(value -> !isBlank(value))
                        .findFirst()
                        .orElse(null);
            }
            if (isBlank(phone)) phone = user.getPhone();
        }
        return new SportsAuctionTeamContactResponse(playerId, name,
                SportsFormatUtils.formatBlockAndFlat(user != null ? user.getBlock() : null, flat),
                isBlank(phone) ? null : phone.trim(), captain);
    }

    /**
     * The registration of this person. Without an account to go by, the name must belong to exactly
     * one registration, so that one resident is never given another's number.
     */
    private static SportsEventRegistration registrationFor(String name, AppUser user,
                                                           List<SportsEventRegistration> registrations) {
        List<SportsEventRegistration> named = registrations.stream()
                .filter(r -> sameName(r.getPlayerName() != null ? r.getPlayerName()
                        : (r.getUser() != null ? r.getUser().getFullName() : null), name))
                .filter(r -> user == null || Objects.equals(userId(r.getUser()), user.getId()))
                .toList();
        return user != null || named.size() == 1 ? named.stream().findFirst().orElse(null) : null;
    }

    private static Long userId(AppUser user) {
        return user != null ? user.getId() : null;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static boolean sameName(String a, String b) {
        return a != null && b != null && normalize(a).equals(normalize(b));
    }

    private static String normalize(String name) {
        return name.trim().replaceAll("\\s+", " ").toLowerCase();
    }
}
