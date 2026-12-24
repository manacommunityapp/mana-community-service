package com.manacommunity.api.sports.repository;

import com.manacommunity.api.sports.dto.LiveStreamSummary;
import com.manacommunity.api.sports.model.SportsMatchStream;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface SportsMatchStreamRepository extends JpaRepository<SportsMatchStream, Long> {
    Optional<SportsMatchStream> findByMatchId(Long matchId);

    Optional<SportsMatchStream> findByEventId(Long eventId);

    // Used during config deletion; entity-level delete so cameras/messages cascade
    List<SportsMatchStream> findAllByMatchIdIn(List<Long> matchIds);

    @Query("""
            select new com.manacommunity.api.sports.dto.LiveStreamSummary(m.id,
                   coalesce(s.title, concat(coalesce(a.teamName, m.placeholderTeamA, 'TBD'), ' vs ',
                                            coalesce(b.teamName, m.placeholderTeamB, 'TBD'))),
                   s.startedAt)
            from SportsMatchStream s join SportsTournamentMatch m on m.id = s.matchId
                 left join m.teamA a left join m.teamB b
            where m.community.id = :communityId
              and s.status = com.manacommunity.api.sports.model.StreamStatus.LIVE
            order by s.startedAt desc
            """)
    List<LiveStreamSummary> findLiveMatchStreams(@Param("communityId") Long communityId);

    @Query("""
            select new com.manacommunity.api.sports.dto.LiveStreamSummary(e.id, coalesce(s.title, e.title), s.startedAt)
            from SportsMatchStream s join EventCommunity e on e.id = s.eventId
            where e.community.id = :communityId
              and s.status = com.manacommunity.api.sports.model.StreamStatus.LIVE
            order by s.startedAt desc
            """)
    List<LiveStreamSummary> findLiveEventStreams(@Param("communityId") Long communityId);
}
