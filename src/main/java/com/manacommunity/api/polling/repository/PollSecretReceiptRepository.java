package com.manacommunity.api.polling.repository;

import com.manacommunity.api.polling.entity.PollSecretReceipt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface PollSecretReceiptRepository extends JpaRepository<PollSecretReceipt, Long> {
    List<PollSecretReceipt> findByPollId(Long pollId);
    Optional<PollSecretReceipt> findByPollIdAndReceiptCode(Long pollId, String receiptCode);
    boolean existsByPollIdAndNullifierHash(Long pollId, String nullifierHash);
}
