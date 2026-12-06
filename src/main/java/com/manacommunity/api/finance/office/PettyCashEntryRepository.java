package com.manacommunity.api.finance.office;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface PettyCashEntryRepository extends JpaRepository<PettyCashEntry, Long> {

    List<PettyCashEntry> findByCommunityIdAndStatus(Long communityId, PettyCashEntry.Status status);

    List<PettyCashEntry> findByCommunityIdAndEntryDateBetweenOrderByEntryDateAscIdAsc(Long communityId, LocalDate from, LocalDate to);
}
