package com.manacommunity.api.finance.personal.repository;

import com.manacommunity.api.finance.personal.entity.PersonalReceipt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface PersonalReceiptRepository extends JpaRepository<PersonalReceipt, String> {
    List<PersonalReceipt> findByUserIdOrderByCreatedAtDesc(Long userId);
    Optional<PersonalReceipt> findByIdAndUserId(String id, Long userId);
}
