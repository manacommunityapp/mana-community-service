package com.manacommunity.api.governance.service;

import com.manacommunity.api.governance.entity.CommitteeElection;
import com.manacommunity.api.governance.repository.CommitteeElectionRepository;
import com.manacommunity.api.platform.audit.AuditJournalService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * Automatically advances CommitteeElection phases according to nomination/voting windows
 * (NOMINATIONS_OPEN -> VOTING_OPEN -> CLOSED) and records immutable audit trail transitions.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ElectionLifecycleScheduler {

    private final CommitteeElectionRepository electionRepo;

    @Autowired(required = false)
    private AuditJournalService auditJournalService;

    public void setAuditJournalService(AuditJournalService auditJournalService) {
        this.auditJournalService = auditJournalService;
    }

    @Scheduled(fixedDelay = 60_000)
    @Transactional
    public void scheduledAdvanceElections() {
        advanceScheduledElections(OffsetDateTime.now());
    }

    /**
     * Evaluates active elections against {@code now} and transitions phases when deadlines pass.
     *
     * @return number of elections transitioned
     */
    @Transactional
    public int advanceScheduledElections(OffsetDateTime now) {
        List<CommitteeElection> active = electionRepo.findByStatusIn(List.of("NOMINATIONS_OPEN", "VOTING_OPEN"));
        int transitions = 0;

        for (CommitteeElection election : active) {
            String previous = election.getStatus();
            String next = resolveNextStatus(election, now);
            if (next != null && !next.equals(previous)) {
                election.setStatus(next);
                electionRepo.save(election);
                transitions++;
                log.info("Transitioned election {} from {} to {}", election.getId(), previous, next);
                if (auditJournalService != null) {
                    auditJournalService.recordBusiness(
                            "ELECTION_PHASE_TRANSITIONED",
                            "CommitteeElection",
                            String.valueOf(election.getId()),
                            election.getCommunityId(),
                            Map.of("from", previous, "to", next, "transitionedAt", now.toString()));
                }
            }
        }
        return transitions;
    }

    private String resolveNextStatus(CommitteeElection election, OffsetDateTime now) {
        if ("NOMINATIONS_OPEN".equals(election.getStatus())) {
            boolean nominationEnded = election.getNominationEnd() != null && !election.getNominationEnd().isAfter(now);
            boolean votingStarted = election.getVotingStart() != null && !election.getVotingStart().isAfter(now);
            if (nominationEnded || votingStarted) {
                boolean votingAlreadyEnded = election.getVotingEnd() != null && !election.getVotingEnd().isAfter(now);
                return votingAlreadyEnded ? "CLOSED" : "VOTING_OPEN";
            }
        } else if ("VOTING_OPEN".equals(election.getStatus())) {
            if (election.getVotingEnd() != null && !election.getVotingEnd().isAfter(now)) {
                return "CLOSED";
            }
        }
        return null;
    }
}
