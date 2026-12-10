package com.manacommunity.api.sports.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.identity.portability.entity.CommunityFederationLink;
import com.manacommunity.api.identity.portability.repository.CommunityFederationLinkRepository;
import com.manacommunity.api.sports.model.InterCommunityTournamentLink;
import com.manacommunity.api.sports.model.SportsTournament;
import com.manacommunity.api.sports.repository.InterCommunityTournamentLinkRepository;
import com.manacommunity.api.sports.repository.SportsTournamentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

@Service
@RequiredArgsConstructor
public class InterCommunitySportsService {

    private static final List<String> SPORTS_FEDERATION_LINK_TYPES = List.of("SPORTS_LEAGUE", "FULL");

    private final InterCommunityTournamentLinkRepository linkRepository;
    private final SportsTournamentRepository tournamentRepository;
    private final CommunityFederationLinkRepository federationRepository;

    public record FederatedTournamentSummary(
            Long tournamentId,
            String tournamentName,
            Long hostCommunityId,
            String registrationStatus,
            LocalDate eventDateStart,
            LocalDate eventDateEnd,
            String federationRole, // HOST | INVITED | ACCEPTED
            List<InterCommunityTournamentLink> partnerLinks
    ) {}

    @Transactional
    public InterCommunityTournamentLink invitePartnerCommunity(
            Long tournamentId,
            Long hostCommunityId,
            Long partnerCommunityId,
            Long invitedByUserId) {
        if (hostCommunityId == null || partnerCommunityId == null) {
            throw new IllegalArgumentException("Both hostCommunityId and partnerCommunityId are required");
        }
        if (hostCommunityId.equals(partnerCommunityId)) {
            throw new IllegalArgumentException("Host community cannot invite itself as an external partner");
        }

        SportsTournament tournament = tournamentRepository.findById(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament", tournamentId));

        Long ownerCommunityId = tournament.getCommunity() != null ? tournament.getCommunity().getId() : null;
        if (ownerCommunityId == null || !ownerCommunityId.equals(hostCommunityId)) {
            throw new AccessDeniedException("Only the host community can invite federated partners to this tournament");
        }

        CommunityFederationLink activeFederation = federationRepository
                .findActiveByCommunityAndLinkTypes(hostCommunityId, SPORTS_FEDERATION_LINK_TYPES)
                .stream()
                .filter(f -> (f.getCommunityIdA().equals(hostCommunityId) && f.getCommunityIdB().equals(partnerCommunityId))
                        || (f.getCommunityIdB().equals(hostCommunityId) && f.getCommunityIdA().equals(partnerCommunityId)))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "An ACTIVE SPORTS_LEAGUE or FULL federation link is required before inviting community " + partnerCommunityId));

        linkRepository.findByTournamentIdAndPartnerCommunityId(tournamentId, partnerCommunityId)
                .ifPresent(existing -> {
                    throw new IllegalStateException("Partner community already linked with status: " + existing.getStatus());
                });

        return linkRepository.save(InterCommunityTournamentLink.builder()
                .tournamentId(tournamentId)
                .hostCommunityId(hostCommunityId)
                .partnerCommunityId(partnerCommunityId)
                .federationLinkId(activeFederation.getId())
                .status("INVITED")
                .invitedByUserId(invitedByUserId)
                .build());
    }

    @Transactional
    public InterCommunityTournamentLink respondToInvitation(
            Long tournamentId,
            Long partnerCommunityId,
            boolean accept,
            Long respondedByUserId) {
        if (partnerCommunityId == null) {
            throw new AccessDeniedException("Caller has no assigned community");
        }
        InterCommunityTournamentLink link = linkRepository
                .findByTournamentIdAndPartnerCommunityId(tournamentId, partnerCommunityId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament federation invite", tournamentId));

        if (!link.getPartnerCommunityId().equals(partnerCommunityId)) {
            throw new AccessDeniedException("Only the invited partner community can respond");
        }

        link.setStatus(accept ? "ACCEPTED" : "DECLINED");
        link.setRespondedByUserId(respondedByUserId);
        link.setRespondedAt(Instant.now());
        return linkRepository.save(link);
    }

    @Transactional(readOnly = true)
    public List<InterCommunityTournamentLink> getTournamentLinks(Long tournamentId, Long callerCommunityId) {
        SportsTournament tournament = tournamentRepository.findById(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament", tournamentId));
        Long ownerCommunityId = tournament.getCommunity() != null ? tournament.getCommunity().getId() : null;
        List<InterCommunityTournamentLink> links = linkRepository.findByTournamentIdOrderByCreatedAtDesc(tournamentId);
        boolean participant = (ownerCommunityId != null && ownerCommunityId.equals(callerCommunityId))
                || links.stream().anyMatch(l -> callerCommunityId != null && callerCommunityId.equals(l.getPartnerCommunityId()));
        if (!participant) {
            throw new AccessDeniedException("Tournament federation details restricted to host and invited communities");
        }
        return links;
    }

    @Transactional(readOnly = true)
    public List<FederatedTournamentSummary> getFederatedTournaments(Long callerCommunityId) {
        if (callerCommunityId == null) return List.of();

        Map<Long, String> roleByTournament = new LinkedHashMap<>();
        for (InterCommunityTournamentLink hosted : linkRepository.findHostedFederatedLinks(callerCommunityId)) {
            roleByTournament.putIfAbsent(hosted.getTournamentId(), "HOST");
        }
        for (InterCommunityTournamentLink partner : linkRepository.findPartnerInvitationsAndAccepted(callerCommunityId)) {
            roleByTournament.putIfAbsent(partner.getTournamentId(), partner.getStatus());
        }

        if (roleByTournament.isEmpty()) return List.of();

        List<SportsTournament> tournaments = tournamentRepository.findAllById(roleByTournament.keySet());
        List<FederatedTournamentSummary> result = new ArrayList<>();
        for (SportsTournament t : tournaments) {
            List<InterCommunityTournamentLink> partners = linkRepository.findByTournamentIdOrderByCreatedAtDesc(t.getId());
            result.add(new FederatedTournamentSummary(
                    t.getId(),
                    t.getName(),
                    t.getCommunity() != null ? t.getCommunity().getId() : null,
                    t.getRegistrationStatus() != null ? t.getRegistrationStatus().name() : null,
                    t.getEventDateStart(),
                    t.getEventDateEnd(),
                    roleByTournament.getOrDefault(t.getId(), "HOST"),
                    partners
            ));
        }
        return result;
    }
}
