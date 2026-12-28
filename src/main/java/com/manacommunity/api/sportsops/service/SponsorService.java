package com.manacommunity.api.sportsops.service;

import com.manacommunity.api.sportsops.entity.TournamentSponsor;
import com.manacommunity.api.sportsops.repository.TournamentSponsorRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

@Service
@RequiredArgsConstructor
public class SponsorService {
    private final TournamentSponsorRepository repo;

    public List<TournamentSponsor> getForTournament(Long tournamentId) {
        return repo.findByTournamentId(tournamentId);
    }

    public List<TournamentSponsor> getForTournament(Long communityId, Long tournamentId) {
        return repo.findByTournamentId(tournamentId).stream()
            .filter(s -> s.getCommunityId() == null || java.util.Objects.equals(s.getCommunityId(), communityId))
            .toList();
    }

    public List<TournamentSponsor> getForCommunity(Long communityId) {
        if (communityId == null) {
            return List.of();
        }
        return repo.findByCommunityId(communityId);
    }

    @Transactional
    public TournamentSponsor add(TournamentSponsor sponsor) {
        return repo.save(sponsor);
    }

    @Transactional
    public TournamentSponsor updateStatus(Long id, String status) {
        TournamentSponsor s = repo.findById(id).orElseThrow();
        s.setStatus(status);
        return repo.save(s);
    }

    @Transactional
    public TournamentSponsor updateStatus(Long communityId, Long id, String status) {
        TournamentSponsor s = repo.findById(id)
            .filter(sp -> sp.getCommunityId() == null || java.util.Objects.equals(sp.getCommunityId(), communityId))
            .orElseThrow(() -> new IllegalArgumentException("Sponsor not found"));
        s.setStatus(status);
        return repo.save(s);
    }
}
