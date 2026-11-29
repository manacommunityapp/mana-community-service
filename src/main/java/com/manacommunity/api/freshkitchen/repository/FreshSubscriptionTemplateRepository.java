package com.manacommunity.api.freshkitchen.repository;

import com.manacommunity.api.freshkitchen.model.FreshSubscriptionTemplate;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FreshSubscriptionTemplateRepository extends JpaRepository<FreshSubscriptionTemplate, Long> {
    List<FreshSubscriptionTemplate> findByIsActiveTrueOrderByPriceAsc();
    Optional<FreshSubscriptionTemplate> findByTemplateCode(String templateCode);
}
