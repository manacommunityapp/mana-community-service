package com.manacommunity.api.accounting.repository;

import com.manacommunity.api.accounting.entity.AuditLedgerEntryEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AuditLedgerEntryRepository extends JpaRepository<AuditLedgerEntryEntity, UUID> {

    Optional<AuditLedgerEntryEntity> findTopBySocietyIdOrderBySeqNoDesc(Long societyId);

    List<AuditLedgerEntryEntity> findBySocietyIdOrderBySeqNoAsc(Long societyId);

    Page<AuditLedgerEntryEntity> findBySocietyIdOrderBySeqNoAsc(Long societyId, Pageable pageable);
}
