package com.manacommunity.api.governance.controller;

import com.manacommunity.api.governance.entity.*;
import com.manacommunity.api.governance.repository.*;
import com.manacommunity.api.platform.web.ApiResponse;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/governance")
@RequiredArgsConstructor
public class ElectionController {

    private final CommitteePositionRepository positionRepo;
    private final CommitteeElectionRepository electionRepo;
    private final ElectionNominationRepository nominationRepo;
    private final ElectionVoteRepository voteRepo;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.governance.service.SecretBallotService secretBallotService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.resident.repository.FlatMembershipRepository flatMembershipRepo;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.governance.service.CommunityBylawService bylawService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.platform.audit.AuditJournalService auditJournalService;

    // ── Positions ─────────────────────────────────────────────────────────────

    @GetMapping("/positions")
    public ResponseEntity<ApiResponse<List<CommitteePosition>>> getPositions(@AuthenticationPrincipal UserPrincipal principal) {
        requirePrincipal(principal);
        Long communityId = requireCommunityId(principal);
        return ok(positionRepo.findByCommunityId(communityId));
    }

    @PostMapping("/positions")
    public ResponseEntity<ApiResponse<CommitteePosition>> createPosition(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody CommitteePosition position) {
        requireCommunityStaff(principal);
        position.setCommunityId(resolveScopedCommunityId(principal, position.getCommunityId()));
        return ok(positionRepo.save(position));
    }

    // ── Elections ─────────────────────────────────────────────────────────────

    @GetMapping("/elections")
    public ResponseEntity<ApiResponse<List<CommitteeElection>>> getElections(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String status) {
        requirePrincipal(principal);
        Long communityId = requireCommunityId(principal);
        List<CommitteeElection> list = status != null
                ? electionRepo.findByCommunityIdAndStatus(communityId, status)
                : electionRepo.findByCommunityIdOrderByCreatedAtDesc(communityId);
        return ok(list);
    }

    @PostMapping("/elections")
    public ResponseEntity<ApiResponse<CommitteeElection>> createElection(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody CommitteeElection election) {
        requireCommunityStaff(principal);
        election.setCommunityId(resolveScopedCommunityId(principal, election.getCommunityId()));
        var bylaws = bylawService != null && election.getCommunityId() != null
                ? bylawService.getEffectiveConfig(election.getCommunityId())
                : null;
        OffsetDateTime now = OffsetDateTime.now();
        int nomDays = bylaws != null && bylaws.getNominationWindowDays() != null ? bylaws.getNominationWindowDays() : 7;
        int voteDays = bylaws != null && bylaws.getVotingWindowDays() != null ? bylaws.getVotingWindowDays() : 3;
        if (election.getNominationStart() == null) election.setNominationStart(now);
        if (election.getNominationEnd() == null) election.setNominationEnd(election.getNominationStart().plusDays(nomDays));
        if (election.getVotingStart() == null) election.setVotingStart(election.getNominationEnd());
        if (election.getVotingEnd() == null) election.setVotingEnd(election.getVotingStart().plusDays(voteDays));
        election.setStatus("NOMINATIONS_OPEN");
        CommitteeElection saved = electionRepo.save(election);
        if (auditJournalService != null) {
            auditJournalService.recordBusiness(
                    "ELECTION_CREATED", "CommitteeElection", String.valueOf(saved.getId()),
                    saved.getCommunityId(), Map.of("positionId", saved.getPositionId(), "status", saved.getStatus()));
        }
        return ok(saved);
    }

    @GetMapping("/elections/{id}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getElection(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        requirePrincipal(principal);
        return electionRepo.findById(id).map(election -> {
            requireSameCommunity(principal, election.getCommunityId());
            List<ElectionNomination> nominations = nominationRepo.findByElectionId(id);
            List<Object[]> voteCounts = voteRepo.countVotesByNomination(id);
            Map<Long, Long> countMap = voteCounts.stream()
                    .collect(Collectors.toMap(r -> (Long) r[0], r -> (Long) r[1]));

            List<Map<String, Object>> nominationDtos = nominations.stream().map(n -> {
                Map<String, Object> dto = new LinkedHashMap<>();
                dto.put("id", n.getId());
                dto.put("nomineeId", n.getNomineeId());
                dto.put("manifesto", n.getManifesto());
                dto.put("nominatedAt", n.getNominatedAt());
                dto.put("voteCount", countMap.getOrDefault(n.getId(), 0L));
                return dto;
            }).toList();

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("election", election);
            result.put("nominations", nominationDtos);
            result.put("totalVotes", voteRepo.countByElectionId(id));
            return ok(result);
        }).orElse(notFound());
    }

    // ── Nominations ───────────────────────────────────────────────────────────

    @PostMapping("/elections/{id}/nominate")
    @Transactional
    public ResponseEntity<ApiResponse<ElectionNomination>> nominate(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        requirePrincipal(principal);
        return electionRepo.findById(id).map(election -> {
            requireSameCommunity(principal, election.getCommunityId());
            OffsetDateTime now = OffsetDateTime.now();
            if (!"NOMINATIONS_OPEN".equals(election.getStatus())
                    || (election.getNominationEnd() != null && election.getNominationEnd().isBefore(now))) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .<ApiResponse<ElectionNomination>>body(ApiResponse.<ElectionNomination>error(
                                "Nominations are not open for this election"));
            }
            Long nomineeId = body != null && body.get("nomineeId") != null
                    ? Long.valueOf(body.get("nomineeId").toString())
                    : principal.getUserId();
            if (!principal.getUserId().equals(nomineeId) && !isStaff(principal)) {
                throw new AccessDeniedException("Residents may only submit nominations for themselves.");
            }
            if (flatMembershipRepo != null) {
                var memberships = flatMembershipRepo.findByUserIdWithFlatAndCommunity(nomineeId);
                boolean memberInCommunity = memberships.stream()
                        .anyMatch(m -> m.getFlat() != null
                                && m.getFlat().getCommunity() != null
                                && election.getCommunityId().equals(m.getFlat().getCommunity().getId()));
                if (!memberInCommunity) {
                    return ResponseEntity.status(HttpStatus.FORBIDDEN)
                            .<ApiResponse<ElectionNomination>>body(ApiResponse.<ElectionNomination>error(
                                    "Nominee is not a verified resident of this community"));
                }
            }
            if (nominationRepo.findByElectionIdAndNomineeId(id, nomineeId).isPresent()) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .<ApiResponse<ElectionNomination>>body(ApiResponse.<ElectionNomination>error(
                                "Already nominated"));
            }
            ElectionNomination nomination = ElectionNomination.builder()
                    .electionId(id)
                    .nomineeId(nomineeId)
                    .manifesto(body.containsKey("manifesto") ? body.get("manifesto").toString() : null)
                    .build();
            ElectionNomination saved = nominationRepo.save(nomination);
            if (auditJournalService != null) {
                auditJournalService.recordBusiness(
                        "ELECTION_NOMINATION_SUBMITTED", "ElectionNomination", String.valueOf(saved.getId()),
                        election.getCommunityId(), Map.of("electionId", id, "nomineeId", nomineeId));
            }
            return ok(saved);
        }).orElse(notFound());
    }

    // ── Voting ────────────────────────────────────────────────────────────────

    @PostMapping("/elections/{id}/vote")
    @Transactional
    public ResponseEntity<ApiResponse<Void>> vote(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        requirePrincipal(principal);
        return electionRepo.findById(id).map(election -> {
            requireSameCommunity(principal, election.getCommunityId());
            if (!"VOTING_OPEN".equals(election.getStatus())) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .<ApiResponse<Void>>body(ApiResponse.error(
                                "Voting is not open for this election"));
            }
            if (body != null && body.get("voterId") != null) {
                Long claimedVoterId = Long.valueOf(body.get("voterId").toString());
                if (!principal.getUserId().equals(claimedVoterId)) {
                    throw new AccessDeniedException("Cannot cast an election vote on behalf of another user.");
                }
            }
            Long voterId = principal.getUserId();
            if (flatMembershipRepo != null) {
                boolean memberInCommunity = flatMembershipRepo.findByUserIdWithFlatAndCommunity(voterId).stream()
                        .anyMatch(m -> m.getFlat() != null
                                && m.getFlat().getCommunity() != null
                                && election.getCommunityId().equals(m.getFlat().getCommunity().getId())
                                && !"REVOKED".equalsIgnoreCase(m.getAppAccessStatus()));
                if (!memberInCommunity) {
                    throw new AccessDeniedException("Only verified active residents of this community may vote.");
                }
            }
            if (voteRepo.findByElectionIdAndVoterId(id, voterId).isPresent()) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .<ApiResponse<Void>>body(ApiResponse.error("Already voted"));
            }
            Long nominationId = Long.valueOf(body.get("nominationId").toString());
            try {
                voteRepo.save(ElectionVote.builder()
                        .electionId(id).voterId(voterId).nominationId(nominationId).build());
                return ok((Void) null);
            } catch (DataIntegrityViolationException e) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .<ApiResponse<Void>>body(ApiResponse.error("Already voted"));
            }
        }).orElse(notFound());
    }

    // ── Tamper-Evident Secret Ballot (Blind Signatures) ──────────────────────

    @GetMapping("/elections/{id}/public-key")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getElectionPublicKey(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        requirePrincipal(principal);
        CommitteeElection election = electionRepo.findById(id).orElse(null);
        if (election == null || secretBallotService == null) return notFound();
        requireSameCommunity(principal, election.getCommunityId());
        return ok(secretBallotService.getElectionPublicKey(id));
    }

    @PostMapping("/elections/{id}/blind-token")
    public ResponseEntity<ApiResponse<Map<String, Object>>> issueBlindToken(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        requirePrincipal(principal);
        CommitteeElection election = electionRepo.findById(id).orElse(null);
        if (election == null || secretBallotService == null) return notFound();
        requireSameCommunity(principal, election.getCommunityId());
        Long flatId = Long.valueOf(body.get("flatId").toString());
        if (body.get("userId") != null) {
            Long claimedUserId = Long.valueOf(body.get("userId").toString());
            if (!principal.getUserId().equals(claimedUserId)) {
                throw new AccessDeniedException("Cannot issue a blind ballot token on behalf of another user.");
            }
        }
        Long userId = principal.getUserId();
        String blindedMessageHex = body.get("blindedMessageHex").toString();
        return ok(secretBallotService.issueBlindToken(id, flatId, userId, blindedMessageHex));
    }

    @PostMapping("/elections/{id}/secret-ballot")
    public ResponseEntity<ApiResponse<Map<String, Object>>> castSecretBallot(
            @PathVariable Long id,
            @RequestBody Map<String, Object> body) {
        if (secretBallotService == null) return notFound();
        Long nominationId = Long.valueOf(body.get("nominationId").toString());
        String tokenHex = body.get("tokenHex").toString();
        String unblindedSignatureHex = body.get("unblindedSignatureHex").toString();
        return ok(secretBallotService.castSecretBallot(id, nominationId, tokenHex, unblindedSignatureHex));
    }

    @GetMapping("/elections/{id}/audit")
    public ResponseEntity<ApiResponse<Map<String, Object>>> auditSecretBallots(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String receiptCode) {
        requirePrincipal(principal);
        CommitteeElection election = electionRepo.findById(id).orElse(null);
        if (election == null || secretBallotService == null) return notFound();
        requireSameCommunity(principal, election.getCommunityId());
        return ok(secretBallotService.verifyBallotAuditChain(id, receiptCode));
    }

    @PutMapping("/elections/{id}/status")
    @Transactional
    public ResponseEntity<ApiResponse<CommitteeElection>> updateStatus(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, String> body) {
        requireCommunityStaff(principal);
        return electionRepo.findById(id).map(election -> {
            requireSameCommunity(principal, election.getCommunityId());
            String previous = election.getStatus();
            election.setStatus(body.get("status"));
            CommitteeElection saved = electionRepo.save(election);
            if (auditJournalService != null) {
                auditJournalService.recordBusiness(
                        "ELECTION_STATUS_UPDATED", "CommitteeElection", String.valueOf(id),
                        saved.getCommunityId(), Map.of("from", previous != null ? previous : "", "to", saved.getStatus()));
            }
            return ok(saved);
        }).orElse(notFound());
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private void requirePrincipal(UserPrincipal principal) {
        if (principal == null || principal.getUserId() == null) {
            throw new AccessDeniedException("Authentication required.");
        }
    }

    private Long requireCommunityId(UserPrincipal principal) {
        Long commId = principal.getCommunityId();
        if (commId == null) {
            throw new AccessDeniedException("No community is associated with this account.");
        }
        return commId;
    }

    private boolean isSuperAdmin(UserPrincipal principal) {
        return principal.getAuthorities().stream()
                .anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
    }

    private boolean isStaff(UserPrincipal principal) {
        return principal.getAuthorities().stream()
                .map(org.springframework.security.core.GrantedAuthority::getAuthority)
                .anyMatch(a -> Set.of("ROLE_ADMIN", "ROLE_COMMUNITY_ADMIN", "ROLE_COMMITTEE_MEMBER", "ROLE_SUPER_ADMIN").contains(a));
    }

    private void requireCommunityStaff(UserPrincipal principal) {
        requirePrincipal(principal);
        if (!isStaff(principal)) {
            throw new AccessDeniedException("Community governance committee or admin privileges required.");
        }
    }

    private void requireSameCommunity(UserPrincipal principal, Long targetCommunityId) {
        if (isSuperAdmin(principal)) return;
        Long callerCommunityId = requireCommunityId(principal);
        if (targetCommunityId == null || !callerCommunityId.equals(targetCommunityId)) {
            throw new AccessDeniedException("Cross-community governance access denied.");
        }
    }

    private Long resolveScopedCommunityId(UserPrincipal principal, Long requestedCommunityId) {
        if (isSuperAdmin(principal)) {
            return requestedCommunityId != null ? requestedCommunityId : requireCommunityId(principal);
        }
        Long callerCommunityId = requireCommunityId(principal);
        if (requestedCommunityId != null && !callerCommunityId.equals(requestedCommunityId)) {
            throw new AccessDeniedException("Cannot act on another community's election.");
        }
        return callerCommunityId;
    }

    private <T> ResponseEntity<ApiResponse<T>> ok(T data) {
        return ResponseEntity.ok(ApiResponse.ok(data));
    }

    @SuppressWarnings("unchecked")
    private <T> ResponseEntity<ApiResponse<T>> notFound() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body((ApiResponse<T>) ApiResponse.error("Not found"));
    }
}
