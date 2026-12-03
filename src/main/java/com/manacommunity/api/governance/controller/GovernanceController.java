package com.manacommunity.api.governance.controller;

import com.manacommunity.api.governance.dto.GovernanceDtos;
import com.manacommunity.api.governance.dto.GovernanceDtos.*;
import com.manacommunity.api.governance.entity.*;
import com.manacommunity.api.governance.repository.*;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@RestController
@RequestMapping("/api/governance")
@RequiredArgsConstructor
public class GovernanceController {

    private final GovernanceMeetingRepository meetingRepo;
    private final GovernanceProposalRepository proposalRepo;
    private final GovernanceBallotRepository ballotRepo;
    private final GovernanceResolutionRepository resolutionRepo;
    private final GovernanceVaultDocumentRepository vaultRepo;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.governance.service.AgmQuorumService agmQuorumService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private GovernanceBallotVoteRepository ballotVoteRepo;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private GovernanceResolutionVoteRepository resolutionVoteRepo;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.governance.service.VotingEligibilityService eligibilityService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.polling.engine.PollQuorumEngine pollQuorumEngine;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.governance.service.CommunityBylawService bylawService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.governance.service.GovernanceCommitteeApprovalService approvalService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.platform.audit.AuditJournalService auditJournalService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.resident.repository.FlatMembershipRepository flatMembershipRepo;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private GovernanceProposalSupportRepository proposalSupportRepo;

    private final Set<String> fallbackProposalSupportKeys = ConcurrentHashMap.newKeySet();

    // ── Stats ─────────────────────────────────────────────────────────────────

    @GetMapping("/stats")
    public ResponseEntity<StatsDto> getStats(@AuthenticationPrincipal UserPrincipal principal) {
        requirePrincipal(principal);
        Long communityId = requireCommunityId(principal);
        return ResponseEntity.ok(StatsDto.builder()
                .upcomingMeetings(meetingRepo.countByCommunityIdAndStatus(communityId, "SCHEDULED"))
                .activeProposals(proposalRepo.countByCommunityIdAndStatus(communityId, "OPEN"))
                .openVotes(ballotRepo.countByCommunityIdAndStatus(communityId, "ACTIVE"))
                .passedResolutions(resolutionRepo.countByCommunityIdAndStatus(communityId, "PASSED"))
                .actionItemsOpen(0L)
                .myMeetingsAttended(0L)
                .myVotesRecorded(0L)
                .build());
    }

    // ── Meetings ──────────────────────────────────────────────────────────────

    @GetMapping("/meetings")
    public ResponseEntity<List<MeetingDto>> getMeetings(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String type) {
        requirePrincipal(principal);
        Long communityId = requireCommunityId(principal);
        List<GovernanceMeeting> list = (type != null && !type.isBlank())
                ? meetingRepo.findByCommunityIdAndTypeOrderByMeetingDateDesc(communityId, type)
                : meetingRepo.findByCommunityIdOrderByMeetingDateDesc(communityId);
        return ResponseEntity.ok(list.stream().map(this::toMeetingDto).toList());
    }

    @GetMapping("/meetings/{id}")
    public ResponseEntity<MeetingDto> getMeeting(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        requirePrincipal(principal);
        return meetingRepo.findById(id)
                .map(m -> {
                    requireSameCommunity(principal, m.getCommunityId());
                    return ResponseEntity.ok(toMeetingDto(m));
                })
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/meetings")
    public ResponseEntity<MeetingDto> createMeeting(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody GovernanceMeeting meeting) {
        requireCommunityStaff(principal);
        meeting.setCommunityId(resolveScopedCommunityId(principal, meeting.getCommunityId()));
        CommunityBylawConfig bylaws = (bylawService != null && meeting.getCommunityId() != null)
                ? bylawService.getEffectiveConfig(meeting.getCommunityId())
                : null;
        if (bylaws != null) {
            if (meeting.getRequiredQuorumPct() == null || meeting.getRequiredQuorumPct().compareTo(java.math.BigDecimal.ZERO) <= 0) {
                meeting.setRequiredQuorumPct(bylaws.getDefaultQuorumPct());
            }
            if (meeting.getMaxProxiesPerHolder() <= 0) {
                meeting.setMaxProxiesPerHolder(bylaws.getMaxProxiesPerHolder());
            }
        }
        GovernanceMeeting saved = meetingRepo.save(meeting);
        if (auditJournalService != null) {
            auditJournalService.recordBusiness("MEETING_CREATED", "GovernanceMeeting",
                    String.valueOf(saved.getId()), saved.getCommunityId(),
                    Map.of("title", saved.getTitle(), "type", saved.getType()));
        }
        return ResponseEntity.ok(toMeetingDto(saved));
    }

    @PostMapping("/meetings/{id}/rsvp")
    @Transactional
    public ResponseEntity<Map<String, Object>> rsvp(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        requirePrincipal(principal);
        return meetingRepo.findById(id).map(m -> {
            requireSameCommunity(principal, m.getCommunityId());
            m.setQuorumConfirmed(m.getQuorumConfirmed() + 1);
            meetingRepo.save(m);
            return ResponseEntity.ok(Map.<String, Object>of(
                    "success", true,
                    "quorumConfirmed", m.getQuorumConfirmed(),
                    "mode", body != null ? body.getOrDefault("mode", "PHYSICAL") : "PHYSICAL"
            ));
        }).orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/meetings/{id}/register-proxy")
    public ResponseEntity<AgmAttendanceLedger> registerProxy(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        requirePrincipal(principal);
        if (agmQuorumService == null) return ResponseEntity.notFound().build();
        GovernanceMeeting meeting = meetingRepo.findById(id).orElse(null);
        if (meeting == null) return ResponseEntity.notFound().build();
        requireSameCommunity(principal, meeting.getCommunityId());
        Long flatId = Long.valueOf(body.get("flatId").toString());
        Long ownerUserId = resolveActorUserId(principal, body, "ownerUserId", true);
        Long proxyHolderUserId = Long.valueOf(body.get("proxyHolderUserId").toString());
        return ResponseEntity.ok(agmQuorumService.registerProxy(id, flatId, ownerUserId, proxyHolderUserId));
    }

    @PostMapping("/meetings/{id}/checkin")
    public ResponseEntity<Map<String, Object>> checkInAgm(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        requirePrincipal(principal);
        if (agmQuorumService == null) return ResponseEntity.notFound().build();
        GovernanceMeeting meeting = meetingRepo.findById(id).orElse(null);
        if (meeting == null) return ResponseEntity.notFound().build();
        requireSameCommunity(principal, meeting.getCommunityId());
        Long flatId = Long.valueOf(body.get("flatId").toString());
        Long userId = resolveActorUserId(principal, body, "userId", true);
        String role = body.getOrDefault("attendeeRole", "OWNER").toString();
        String mode = body.getOrDefault("attendanceMode", "IN_PERSON_QR").toString();
        return ResponseEntity.ok(agmQuorumService.checkIn(id, flatId, userId, role, mode));
    }

    @PostMapping("/meetings/{id}/revoke-proxy")
    public ResponseEntity<Map<String, Object>> revokeProxy(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        requirePrincipal(principal);
        if (agmQuorumService == null) return ResponseEntity.notFound().build();
        GovernanceMeeting meeting = meetingRepo.findById(id).orElse(null);
        if (meeting == null) return ResponseEntity.notFound().build();
        requireSameCommunity(principal, meeting.getCommunityId());
        Long flatId = Long.valueOf(body.get("flatId").toString());
        Long ownerUserId = resolveActorUserId(principal, body, "ownerUserId", true);
        return ResponseEntity.ok(agmQuorumService.revokeProxy(id, flatId, ownerUserId));
    }

    @GetMapping("/meetings/{id}/quorum")
    public ResponseEntity<Map<String, Object>> getLiveQuorum(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        requirePrincipal(principal);
        if (agmQuorumService == null) return ResponseEntity.notFound().build();
        GovernanceMeeting meeting = meetingRepo.findById(id).orElse(null);
        if (meeting == null) return ResponseEntity.notFound().build();
        requireSameCommunity(principal, meeting.getCommunityId());
        return ResponseEntity.ok(agmQuorumService.getLiveQuorumStatus(id));
    }

    @PostMapping("/resolutions/{id}/open-voting")
    public ResponseEntity<GovernanceResolution> openResolutionVoting(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        requireCommunityStaff(principal);
        if (agmQuorumService == null) return ResponseEntity.notFound().build();
        GovernanceResolution resolution = resolutionRepo.findById(id).orElse(null);
        if (resolution == null) return ResponseEntity.notFound().build();
        requireSameCommunity(principal, resolution.getCommunityId());
        Long meetingId = Long.valueOf(body.get("meetingId").toString());
        return ResponseEntity.ok(agmQuorumService.openResolutionVoting(id, meetingId));
    }

    // ── Proposals ─────────────────────────────────────────────────────────────

    @GetMapping("/proposals")
    public ResponseEntity<List<ProposalDto>> getProposals(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String category) {
        requirePrincipal(principal);
        Long communityId = requireCommunityId(principal);
        List<GovernanceProposal> list = (category != null && !category.isBlank() && !category.equals("ALL"))
                ? proposalRepo.findByCommunityIdAndCategoryOrderByCreatedAtDesc(communityId, category)
                : proposalRepo.findByCommunityIdOrderByCreatedAtDesc(communityId);
        Set<Long> supportedIds = Set.of();
        if (proposalSupportRepo != null && !list.isEmpty()) {
            List<Long> ids = list.stream().map(GovernanceProposal::getId).toList();
            supportedIds = proposalSupportRepo.findByUserIdAndProposalIdIn(principal.getUserId(), ids)
                    .stream().map(GovernanceProposalSupport::getProposalId)
                    .collect(java.util.stream.Collectors.toSet());
        }
        final Set<Long> supportedFinal = supportedIds;
        return ResponseEntity.ok(list.stream().map(p -> toProposalDto(p, supportedFinal.contains(p.getId()))).toList());
    }

    @PostMapping("/proposals")
    public ResponseEntity<ProposalDto> createProposal(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody GovernanceProposal proposal) {
        requirePrincipal(principal);
        proposal.setCommunityId(resolveScopedCommunityId(principal, proposal.getCommunityId()));
        proposal.setSubmittedBy(principal.getUserId());
        proposal.setStatus("OPEN");
        proposal.setSupportCount(0);
        return ResponseEntity.ok(toProposalDto(proposalRepo.save(proposal), false));
    }

    @PostMapping("/proposals/{id}/support")
    @Transactional
    public ResponseEntity<Map<String, Object>> supportProposal(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        requirePrincipal(principal);
        return proposalRepo.findById(id).<ResponseEntity<Map<String, Object>>>map(p -> {
            requireSameCommunity(principal, p.getCommunityId());
            Long userId = principal.getUserId();
            if (proposalSupportRepo != null) {
                if (proposalSupportRepo.existsByProposalIdAndUserId(id, userId)) {
                    return ResponseEntity.status(HttpStatus.CONFLICT)
                            .body(Map.<String, Object>of(
                                    "error", "You have already supported this proposal.",
                                    "supportCount", p.getSupportCount(),
                                    "hasUserSupported", true));
                }
                proposalSupportRepo.save(GovernanceProposalSupport.builder()
                        .proposalId(id)
                        .communityId(p.getCommunityId())
                        .userId(userId)
                        .build());
            } else {
                String key = id + ":" + userId;
                if (!fallbackProposalSupportKeys.add(key)) {
                    return ResponseEntity.status(HttpStatus.CONFLICT)
                            .body(Map.<String, Object>of(
                                    "error", "You have already supported this proposal.",
                                    "supportCount", p.getSupportCount(),
                                    "hasUserSupported", true));
                }
            }
            p.setSupportCount(p.getSupportCount() + 1);
            proposalRepo.save(p);
            return ResponseEntity.ok(Map.<String, Object>of(
                    "success", true,
                    "supportCount", p.getSupportCount(),
                    "hasUserSupported", true
            ));
        }).orElse(ResponseEntity.notFound().build());
    }

    // ── Ballots ───────────────────────────────────────────────────────────────

    @GetMapping("/ballots")
    public ResponseEntity<List<BallotDto>> getBallots(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String status) {
        requirePrincipal(principal);
        Long communityId = requireCommunityId(principal);
        List<GovernanceBallot> list = (status != null && !status.isBlank())
                ? ballotRepo.findByCommunityIdAndStatusOrderByCreatedAtDesc(communityId, status)
                : ballotRepo.findByCommunityIdOrderByCreatedAtDesc(communityId);
        return ResponseEntity.ok(list.stream().map(this::toBallotDto).toList());
    }

    @PostMapping("/ballots/{id}/vote")
    @Transactional
    public ResponseEntity<Map<String, Object>> castVote(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        requirePrincipal(principal);
        return ballotRepo.findById(id).<ResponseEntity<Map<String, Object>>>map(b -> {
            requireSameCommunity(principal, b.getCommunityId());
            if (!"ACTIVE".equalsIgnoreCase(b.getStatus())
                    || (b.getCloseAt() != null && b.getCloseAt().isBefore(java.time.LocalDateTime.now()))) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(Map.<String, Object>of("error", "Ballot is closed or inactive"));
            }

            Long userId = resolveActorUserId(principal, body, "userId", false);
            Long flatId = body != null && body.get("flatId") != null
                    ? Long.valueOf(body.get("flatId").toString())
                    : resolveDefaultFlatId(userId, b.getCommunityId());
            if (flatId == null) {
                return ResponseEntity.badRequest()
                        .body(Map.<String, Object>of("error", "Verified flat membership is required for one-flat-one-vote ballot verification"));
            }
            verifyFlatMembershipIfAvailable(userId, flatId, b.getCommunityId());

            if (ballotVoteRepo != null) {
                if (ballotVoteRepo.existsByBallotIdAndFlatId(id, flatId)) {
                    return ResponseEntity.status(HttpStatus.CONFLICT)
                            .body(Map.<String, Object>of("error", "One-flat-one-vote rule: this flat has already voted on ballot " + id));
                }
                if (ballotVoteRepo.existsByBallotIdAndVoterUserId(id, userId)) {
                    return ResponseEntity.status(HttpStatus.CONFLICT)
                            .body(Map.<String, Object>of("error", "Duplicate vote blocked: user has already voted on ballot " + id));
                }
            }

            CommunityBylawConfig bylaws = (bylawService != null)
                    ? bylawService.getEffectiveConfig(b.getCommunityId())
                    : null;
            String votingMode = bylaws != null ? bylaws.getDefaultVotingMode() : "ONE_FLAT_ONE_VOTE";
            int cutoffDays = bylaws != null && bylaws.getDefaulterCutoffDays() != null ? bylaws.getDefaulterCutoffDays() : 90;
            boolean ownersOnly = bylaws == null || Boolean.TRUE.equals(bylaws.getOwnersOnlyVoting());

            java.math.BigDecimal weight = java.math.BigDecimal.ONE;
            String snapshot = votingMode + "|ELIGIBLE";
            if (eligibilityService != null) {
                var eligibility = eligibilityService.evaluate(
                        b.getCommunityId(), flatId, userId, votingMode, cutoffDays, ownersOnly, java.time.LocalDate.now());
                if (!eligibility.eligible()) {
                    return ResponseEntity.status(org.springframework.http.HttpStatus.FORBIDDEN)
                            .body(Map.<String, Object>of("error", eligibility.message(), "reasonCode", eligibility.reasonCode()));
                }
                weight = eligibility.weightApplied();
                snapshot = eligibility.votingMode() + "|weight=" + weight + "|" + eligibility.reasonCode();
            }

            String selectedOption = String.valueOf(body.getOrDefault("optionId", body.getOrDefault("option", "YES")));
            String receiptHash = "BALLOT-" + id + "-" + sha256Hex(id + ":" + flatId + ":" + userId + ":" + System.nanoTime()).substring(0, 16).toUpperCase();

            if (ballotVoteRepo != null) {
                ballotVoteRepo.save(GovernanceBallotVote.builder()
                        .ballotId(id)
                        .communityId(b.getCommunityId())
                        .flatId(flatId)
                        .voterUserId(userId)
                        .selectedOption(selectedOption)
                        .weightApplied(weight)
                        .eligibilitySnapshot(snapshot)
                        .receiptHash(receiptHash)
                        .build());
            }

            b.setVotesCast(b.getVotesCast() + 1);
            ballotRepo.save(b);
            if (auditJournalService != null) {
                auditJournalService.recordBusiness("BALLOT_VOTE_CAST", "GovernanceBallot", String.valueOf(id),
                        b.getCommunityId(), Map.of("flatId", flatId, "receiptHash", receiptHash, "weightApplied", weight));
            }
            return ResponseEntity.ok(Map.<String, Object>of(
                    "receiptHash", receiptHash,
                    "flatId", flatId,
                    "weightApplied", weight,
                    "votesCast", b.getVotesCast()));
        }).orElse(ResponseEntity.notFound().build());
    }

    // ── Resolutions ───────────────────────────────────────────────────────────

    @GetMapping("/resolutions")
    public ResponseEntity<List<ResolutionDto>> getResolutions(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String status) {
        requirePrincipal(principal);
        Long communityId = requireCommunityId(principal);
        return ResponseEntity.ok(resolutionRepo.findByCommunityIdOrderByPassedOnDesc(communityId)
                .stream()
                .filter(r -> status == null || status.isBlank() || status.equalsIgnoreCase(r.getStatus()))
                .map(this::toResolutionDto).toList());
    }

    @PostMapping("/resolutions")
    @Transactional
    public ResponseEntity<ResolutionDto> createResolution(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody GovernanceResolution resolution) {
        requireCommunityStaff(principal);
        resolution.setCommunityId(resolveScopedCommunityId(principal, resolution.getCommunityId()));
        CommunityBylawConfig bylaws = (bylawService != null && resolution.getCommunityId() != null)
                ? bylawService.getEffectiveConfig(resolution.getCommunityId())
                : null;
        if (resolution.getRequiredQuorumPct() == null && bylaws != null) {
            resolution.setRequiredQuorumPct(bylaws.getDefaultQuorumPct());
        }
        if (resolution.getThresholdPct() == null && bylaws != null) {
            boolean special = "SPECIAL".equalsIgnoreCase(resolution.getResolutionType());
            resolution.setThresholdPct(special ? bylaws.getSpecialResolutionPct() : bylaws.getSimpleMajorityPct());
        }
        if (resolution.getVotingStatus() == null || resolution.getVotingStatus().isBlank()) {
            resolution.setVotingStatus("DRAFT");
        }
        if (resolution.getStatus() == null || resolution.getStatus().isBlank()) {
            resolution.setStatus("PENDING");
        }
        GovernanceResolution saved = resolutionRepo.save(resolution);
        if (auditJournalService != null) {
            auditJournalService.recordBusiness("RESOLUTION_CREATED", "GovernanceResolution",
                    String.valueOf(saved.getId()), saved.getCommunityId(),
                    Map.of("resolutionNumber", saved.getResolutionNumber(), "type", saved.getResolutionType()));
        }
        return ResponseEntity.ok(toResolutionDto(saved));
    }

    @PostMapping("/resolutions/{id}/vote")
    @Transactional
    public ResponseEntity<Map<String, Object>> voteOnResolution(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        requirePrincipal(principal);
        return resolutionRepo.findById(id).<ResponseEntity<Map<String, Object>>>map(r -> {
            requireSameCommunity(principal, r.getCommunityId());
            if (!"VOTING_OPEN".equalsIgnoreCase(r.getVotingStatus())) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(Map.<String, Object>of("error", "Resolution voting is not open (status: " + r.getVotingStatus() + ")"));
            }
            Long userId = resolveActorUserId(principal, body, "userId", false);
            Long flatId = body != null && body.get("flatId") != null
                    ? Long.valueOf(body.get("flatId").toString())
                    : resolveDefaultFlatId(userId, r.getCommunityId());
            if (flatId == null) {
                return ResponseEntity.badRequest()
                        .body(Map.<String, Object>of("error", "Verified flat membership is required for resolution voting"));
            }
            verifyFlatMembershipIfAvailable(userId, flatId, r.getCommunityId());
            if (resolutionVoteRepo == null) {
                return ResponseEntity.internalServerError()
                        .body(Map.<String, Object>of("error", "Resolution voting repository not configured"));
            }
            if (resolutionVoteRepo.existsByResolutionIdAndFlatId(id, flatId)
                    || resolutionVoteRepo.existsByResolutionIdAndVoterUserId(id, userId)) {
                return ResponseEntity.status(org.springframework.http.HttpStatus.CONFLICT)
                        .body(Map.<String, Object>of("error", "Vote already recorded for this flat or user"));
            }

            CommunityBylawConfig bylaws = bylawService != null ? bylawService.getEffectiveConfig(r.getCommunityId()) : null;
            java.math.BigDecimal weight = java.math.BigDecimal.ONE;
            if (eligibilityService != null) {
                var eligibility = eligibilityService.evaluate(
                        r.getCommunityId(),
                        flatId,
                        userId,
                        bylaws != null ? bylaws.getDefaultVotingMode() : "ONE_FLAT_ONE_VOTE",
                        bylaws != null && bylaws.getDefaulterCutoffDays() != null ? bylaws.getDefaulterCutoffDays() : 90,
                        bylaws == null || Boolean.TRUE.equals(bylaws.getOwnersOnlyVoting()),
                        java.time.LocalDate.now());
                if (!eligibility.eligible()) {
                    return ResponseEntity.status(org.springframework.http.HttpStatus.FORBIDDEN)
                            .body(Map.<String, Object>of("error", eligibility.message(), "reasonCode", eligibility.reasonCode()));
                }
                weight = eligibility.weightApplied();
            }

            String choice = String.valueOf(body.getOrDefault("choice", "FOR")).toUpperCase();
            if (!List.of("FOR", "AGAINST", "ABSTAIN").contains(choice)) {
                return ResponseEntity.badRequest().body(Map.<String, Object>of("error", "choice must be FOR, AGAINST, or ABSTAIN"));
            }
            String receiptHash = "RES-" + id + "-" + sha256Hex(id + ":" + flatId + ":" + choice + ":" + System.nanoTime()).substring(0, 16).toUpperCase();
            resolutionVoteRepo.save(GovernanceResolutionVote.builder()
                    .resolutionId(id)
                    .communityId(r.getCommunityId())
                    .flatId(flatId)
                    .voterUserId(userId)
                    .voteChoice(choice)
                    .weightApplied(weight)
                    .receiptHash(receiptHash)
                    .build());

            if (auditJournalService != null) {
                auditJournalService.recordBusiness("RESOLUTION_VOTE_CAST", "GovernanceResolution",
                        String.valueOf(id), r.getCommunityId(),
                        Map.of("flatId", flatId, "choice", choice, "weight", weight, "receiptHash", receiptHash));
            }
            return ResponseEntity.ok(Map.<String, Object>of(
                    "resolutionId", id,
                    "flatId", flatId,
                    "choice", choice,
                    "weightApplied", weight,
                    "receiptHash", receiptHash));
        }).orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/resolutions/{id}/finalize")
    @Transactional
    public ResponseEntity<Map<String, Object>> finalizeResolution(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        requireCommunityStaff(principal);
        return resolutionRepo.findById(id).<ResponseEntity<Map<String, Object>>>map(r -> {
            requireSameCommunity(principal, r.getCommunityId());
            List<GovernanceResolutionVote> votes = resolutionVoteRepo != null
                    ? resolutionVoteRepo.findByResolutionId(id) : List.of();
            long forOpt = 1L;
            long againstOpt = 2L;
            com.manacommunity.api.polling.engine.PollQuorumEngine engine = pollQuorumEngine != null
                    ? pollQuorumEngine : new com.manacommunity.api.polling.engine.PollQuorumEngine();

            List<com.manacommunity.api.polling.engine.PollQuorumEngine.WeightedVote> weightedVotes = votes.stream()
                    .filter(v -> "FOR".equals(v.getVoteChoice()) || "AGAINST".equals(v.getVoteChoice()))
                    .map(v -> new com.manacommunity.api.polling.engine.PollQuorumEngine.WeightedVote(
                            "FOR".equals(v.getVoteChoice()) ? forOpt : againstOpt,
                            v.getWeightApplied() != null ? v.getWeightApplied().doubleValue() : 1.0))
                    .toList();

            boolean quorumMet = true;
            if (r.getMeetingId() != null) {
                quorumMet = meetingRepo.findById(r.getMeetingId())
                        .map(GovernanceMeeting::isQuorumMet)
                        .orElse(true);
            }

            Map<Long, Double> tallies = engine.calculateWeightedTally(weightedVotes);
            double threshold = r.getThresholdPct() != null ? r.getThresholdPct().doubleValue() : 50.0;
            var outcome = engine.evaluateResolution(quorumMet, tallies, forOpt, againstOpt, threshold);

            String newStatus = switch (outcome.status()) {
                case PASSED -> "PASSED";
                case TIED -> "TIED";
                case REJECTED, QUORUM_NOT_MET -> "REJECTED";
            };
            r.setStatus(newStatus);
            r.setVotingStatus(newStatus);
            r.setApprovalPct(java.math.BigDecimal.valueOf(outcome.approvalPercentage()));
            r.setPassedOn("PASSED".equals(newStatus) ? java.time.LocalDate.now() : r.getPassedOn());
            r.setFinalizedAt(java.time.OffsetDateTime.now());
            r.setFinalizedBy(principal != null ? principal.getUserId() : null);
            resolutionRepo.save(r);

            if (auditJournalService != null) {
                auditJournalService.recordBusiness("RESOLUTION_FINALIZED", "GovernanceResolution",
                        String.valueOf(id), r.getCommunityId(),
                        Map.of("status", newStatus, "approvalPct", outcome.approvalPercentage(), "thresholdPct", threshold));
            }
            return ResponseEntity.ok(Map.<String, Object>of(
                    "resolutionId", id,
                    "status", newStatus,
                    "approvalPercentage", outcome.approvalPercentage(),
                    "totalDecisiveWeight", outcome.totalWeightedVotes(),
                    "forWeight", tallies.getOrDefault(forOpt, 0.0),
                    "againstWeight", tallies.getOrDefault(againstOpt, 0.0)));
        }).orElse(ResponseEntity.notFound().build());
    }

    // ── Committee Approvals ───────────────────────────────────────────────────

    @GetMapping("/approvals")
    public ResponseEntity<List<Map<String, Object>>> listCommitteeApprovals(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String status) {
        requirePrincipal(principal);
        if (approvalService == null) return ResponseEntity.ok(List.of());
        return ResponseEntity.ok(approvalService.listApprovals(requireCommunityId(principal), status));
    }

    @PostMapping("/approvals")
    public ResponseEntity<GovernanceCommitteeApproval> createCommitteeApproval(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody GovernanceCommitteeApproval req) {
        requireCommunityStaff(principal);
        if (approvalService == null) return ResponseEntity.notFound().build();
        req.setCommunityId(resolveScopedCommunityId(principal, req.getCommunityId()));
        req.setRequestedBy(principal.getUserId());
        return ResponseEntity.ok(approvalService.createApproval(req));
    }

    @PostMapping("/approvals/{id}/signoff")
    public ResponseEntity<Map<String, Object>> signoffCommitteeApproval(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        requireCommunityStaff(principal);
        if (approvalService == null) return ResponseEntity.notFound().build();
        Long memberUserId = resolveActorUserId(principal, body, "memberUserId", false);
        String decision = String.valueOf(body.getOrDefault("decision", "APPROVE"));
        String remarks = body.containsKey("remarks") && body.get("remarks") != null ? body.get("remarks").toString() : null;
        return ResponseEntity.ok(approvalService.signoff(id, memberUserId, decision, remarks));
    }

    // ── Vault ─────────────────────────────────────────────────────────────────

    @GetMapping("/vault")
    public ResponseEntity<List<VaultDocumentDto>> getVault(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String category) {
        requirePrincipal(principal);
        Long communityId = requireCommunityId(principal);
        List<GovernanceVaultDocument> list = (category != null && !category.isBlank())
                ? vaultRepo.findByCommunityIdAndCategoryOrderByCreatedAtDesc(communityId, category)
                : vaultRepo.findByCommunityIdOrderByCreatedAtDesc(communityId);
        return ResponseEntity.ok(list.stream().map(this::toVaultDto).toList());
    }

    @PostMapping("/vault")
    public ResponseEntity<VaultDocumentDto> uploadVaultDoc(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody GovernanceVaultDocument doc) {
        requireCommunityStaff(principal);
        doc.setCommunityId(resolveScopedCommunityId(principal, doc.getCommunityId()));
        doc.setUploadedBy(principal.getUserId());
        String computedHash = computeVaultHash(doc);
        if (doc.getSha256Hash() == null || doc.getSha256Hash().isBlank()) {
            doc.setSha256Hash(computedHash);
        }
        doc.setDigitalSealVerified(computedHash.equalsIgnoreCase(doc.getSha256Hash()));
        doc.setSealedAt(java.time.OffsetDateTime.now());
        GovernanceVaultDocument saved = vaultRepo.save(doc);
        if (auditJournalService != null) {
            auditJournalService.recordBusiness("VAULT_DOCUMENT_SEALED", "GovernanceVaultDocument",
                    String.valueOf(saved.getId()), saved.getCommunityId(),
                    Map.of("title", saved.getTitle(), "sha256Hash", saved.getSha256Hash()));
        }
        return ResponseEntity.ok(toVaultDto(saved));
    }

    @GetMapping("/vault/{id}/verify")
    public ResponseEntity<Map<String, Object>> verifyVaultDocument(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        requirePrincipal(principal);
        return vaultRepo.findById(id).<ResponseEntity<Map<String, Object>>>map(doc -> {
            requireSameCommunity(principal, doc.getCommunityId());
            String expectedHash = computeVaultHash(doc);
            boolean hashMatches = doc.getSha256Hash() != null && expectedHash.equalsIgnoreCase(doc.getSha256Hash());
            return ResponseEntity.ok(Map.<String, Object>of(
                    "id", doc.getId(),
                    "title", doc.getTitle(),
                    "sha256Hash", doc.getSha256Hash() != null ? doc.getSha256Hash() : "",
                    "expectedSha256Hash", expectedHash,
                    "digitalSealVerified", hashMatches && Boolean.TRUE.equals(doc.getDigitalSealVerified()),
                    "sealedAt", doc.getSealedAt() != null ? doc.getSealedAt().toString() : ""));
        }).orElse(ResponseEntity.notFound().build());
    }

    private void requirePrincipal(UserPrincipal principal) {
        if (principal == null || principal.getUserId() == null) {
            throw new AccessDeniedException("Authentication required.");
        }
    }

    private Long requireCommunityId(UserPrincipal principal) {
        Long communityId = principal.getCommunityId();
        if (communityId == null) {
            throw new AccessDeniedException("No community is associated with this account.");
        }
        return communityId;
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
            throw new AccessDeniedException("Community governance staff privileges required.");
        }
    }

    private void requireSameCommunity(UserPrincipal principal, Long resourceCommunityId) {
        if (isSuperAdmin(principal)) return;
        Long callerCommunityId = requireCommunityId(principal);
        if (resourceCommunityId == null || !callerCommunityId.equals(resourceCommunityId)) {
            throw new AccessDeniedException("Cross-community governance access denied.");
        }
    }

    private Long resolveScopedCommunityId(UserPrincipal principal, Long requestedCommunityId) {
        if (isSuperAdmin(principal)) {
            return requestedCommunityId != null ? requestedCommunityId : requireCommunityId(principal);
        }
        Long callerCommunityId = requireCommunityId(principal);
        if (requestedCommunityId != null && !callerCommunityId.equals(requestedCommunityId)) {
            throw new AccessDeniedException("Cannot act on another community's governance records.");
        }
        return callerCommunityId;
    }

    private Long resolveActorUserId(UserPrincipal principal, Map<String, Object> body, String fieldName, boolean allowStaffOverride) {
        Long authenticatedUserId = principal.getUserId();
        if (body == null || body.get(fieldName) == null) {
            return authenticatedUserId;
        }
        Long claimedUserId = Long.valueOf(body.get(fieldName).toString());
        if (!authenticatedUserId.equals(claimedUserId) && (!allowStaffOverride || !isStaff(principal))) {
            throw new AccessDeniedException("Cannot impersonate or act on behalf of another user.");
        }
        return claimedUserId;
    }

    private void verifyFlatMembershipIfAvailable(Long userId, Long flatId, Long communityId) {
        if (flatMembershipRepo == null || userId == null || flatId == null) return;
        var membershipOpt = flatMembershipRepo.findByUserIdAndFlatId(userId, flatId);
        if (membershipOpt.isEmpty() || "REVOKED".equalsIgnoreCase(membershipOpt.get().getAppAccessStatus())) {
            throw new AccessDeniedException("User is not an active verified member of flat " + flatId);
        }
        var flat = membershipOpt.get().getFlat();
        if (communityId != null && flat != null && flat.getCommunity() != null
                && !communityId.equals(flat.getCommunity().getId())) {
            throw new AccessDeniedException("Flat does not belong to this community.");
        }
    }

    private Long resolveDefaultFlatId(Long userId, Long communityId) {
        if (flatMembershipRepo == null || userId == null) return null;
        return flatMembershipRepo.findByUserIdWithFlatAndCommunity(userId).stream()
                .filter(m -> m.getFlat() != null
                        && m.getFlat().getCommunity() != null
                        && (communityId == null || communityId.equals(m.getFlat().getCommunity().getId())))
                .map(m -> m.getFlat().getId())
                .findFirst()
                .orElse(null);
    }

    private String computeVaultHash(GovernanceVaultDocument doc) {
        String payload = (doc.getDocumentUrl() != null ? doc.getDocumentUrl() : "") + "|"
                + (doc.getTitle() != null ? doc.getTitle() : "") + "|"
                + (doc.getCategory() != null ? doc.getCategory() : "") + "|"
                + (doc.getCommunityId() != null ? doc.getCommunityId() : 0L);
        return sha256Hex(payload);
    }

    private String sha256Hex(String input) {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            return java.util.HexFormat.of().formatHex(digest.digest(input.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    // ── Mappers ───────────────────────────────────────────────────────────────

    private MeetingDto toMeetingDto(GovernanceMeeting m) {
        double pct = m.getQuorumRequired() > 0
                ? Math.round((m.getQuorumConfirmed() * 100.0 / m.getQuorumRequired()) * 10.0) / 10.0
                : 0.0;
        return MeetingDto.builder()
                .id(String.valueOf(m.getId()))
                .type(m.getType())
                .title(m.getTitle())
                .description(m.getDescription())
                .date(m.getMeetingDate() != null ? m.getMeetingDate().toString() : null)
                .time(m.getMeetingTime() != null ? m.getMeetingTime().toString() : null)
                .location(m.getVenue())
                .meetingLink(m.getOnlineLink())
                .status(m.getStatus())
                .quorumConfirmed(m.getQuorumConfirmed())
                .quorumRequired(m.getQuorumRequired())
                .quorumPercentage(pct)
                .isQuorumAchieved(m.getQuorumConfirmed() >= m.getQuorumRequired())
                .hasUserConfirmed(false)
                .attendanceMode("PHYSICAL")
                .agenda(List.of())
                .liveMinutes(List.of())
                .build();
    }

    private ProposalDto toProposalDto(GovernanceProposal p, boolean hasUserSupported) {
        return ProposalDto.builder()
                .id(String.valueOf(p.getId()))
                .title(p.getTitle())
                .description(p.getDescription())
                .category(p.getCategory())
                .type("PROPOSAL")
                .submittedDate(p.getCreatedAt() != null ? p.getCreatedAt().toLocalDate().toString() : null)
                .supportCount(p.getSupportCount())
                .supportThreshold(10)
                .hasUserSupported(hasUserSupported)
                .status(p.getStatus())
                .pros(List.of())
                .cons(List.of())
                .build();
    }

    private BallotDto toBallotDto(GovernanceBallot b) {
        double turnout = b.getTotalEligible() > 0
                ? Math.round((b.getVotesCast() * 100.0 / b.getTotalEligible()) * 10.0) / 10.0
                : 0.0;
        return BallotDto.builder()
                .id(String.valueOf(b.getId()))
                .title(b.getTitle())
                .description(b.getDescription())
                .startDate(b.getCreatedAt() != null ? b.getCreatedAt().toLocalDate().toString() : null)
                .endDate(b.getCloseAt() != null ? b.getCloseAt().toLocalDate().toString() : null)
                .totalEligibleVoters(b.getTotalEligible())
                .totalVotesCast(b.getVotesCast())
                .turnoutPercentage(turnout)
                .minQuorumPercentage(50)
                .isQuorumReached(turnout >= 50)
                .hasUserVoted(false)
                .status(b.getStatus())
                .options(List.of())
                .build();
    }

    private ResolutionDto toResolutionDto(GovernanceResolution r) {
        List<GovernanceResolutionVote> votes = resolutionVoteRepo != null
                ? resolutionVoteRepo.findByResolutionId(r.getId()) : List.of();
        double forWeight = votes.stream().filter(v -> "FOR".equals(v.getVoteChoice()))
                .mapToDouble(v -> v.getWeightApplied() != null ? v.getWeightApplied().doubleValue() : 1.0).sum();
        double againstWeight = votes.stream().filter(v -> "AGAINST".equals(v.getVoteChoice()))
                .mapToDouble(v -> v.getWeightApplied() != null ? v.getWeightApplied().doubleValue() : 1.0).sum();
        long abstainCount = votes.stream().filter(v -> "ABSTAIN".equals(v.getVoteChoice())).count();
        double decisive = forWeight + againstWeight;
        double pctFor = decisive > 0 ? Math.round((forWeight * 100.0 / decisive) * 100.0) / 100.0
                : (r.getApprovalPct() != null ? r.getApprovalPct().doubleValue() : 0.0);

        return ResolutionDto.builder()
                .id(String.valueOf(r.getId()))
                .resolutionNumber(r.getResolutionNumber())
                .title(r.getTitle())
                .passedDate(r.getPassedOn() != null ? r.getPassedOn().toString() : null)
                .status(r.getStatus())
                .documentUrl(r.getDocumentUrl())
                .votingSummary(Map.of(
                        "forVotes", forWeight,
                        "againstVotes", againstWeight,
                        "abstained", abstainCount,
                        "totalPercentageFor", pctFor,
                        "votingStatus", r.getVotingStatus() != null ? r.getVotingStatus() : "DRAFT",
                        "resolutionType", r.getResolutionType() != null ? r.getResolutionType() : "ORDINARY",
                        "thresholdPct", r.getThresholdPct() != null ? r.getThresholdPct().doubleValue() : 50.0))
                .keyProvisions(List.of())
                .build();
    }

    private VaultDocumentDto toVaultDto(GovernanceVaultDocument d) {
        return VaultDocumentDto.builder()
                .id(String.valueOf(d.getId()))
                .title(d.getTitle())
                .category(d.getCategory())
                .fileFormat(d.getFileType())
                .fileSize(d.getFileSizeKb() != null ? d.getFileSizeKb() + " KB" : null)
                .lastUpdated(d.getUpdatedAt() != null ? d.getUpdatedAt().toLocalDate().toString() : null)
                .documentUrl(d.getDocumentUrl())
                .isConfidential(Boolean.TRUE.equals(d.getIsConfidential()))
                .resolutionRef(d.getResolutionRef())
                .digitalSealVerified(Boolean.TRUE.equals(d.getDigitalSealVerified()))
                .sha256Hash(d.getSha256Hash())
                .build();
    }
}
