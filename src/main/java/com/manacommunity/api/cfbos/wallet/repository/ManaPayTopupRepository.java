package com.manacommunity.api.cfbos.wallet.repository;

import com.manacommunity.api.cfbos.wallet.entity.ManaPayTopup;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ManaPayTopupRepository extends JpaRepository<ManaPayTopup, Long> {

    /** Locks the top-up so two confirmations for it credit the wallet once. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from ManaPayTopup t where t.id = :id")
    Optional<ManaPayTopup> findByIdForUpdate(@Param("id") Long id);

    List<ManaPayTopup> findTop20ByUserIdOrderByCreatedAtDesc(Long userId);
}
