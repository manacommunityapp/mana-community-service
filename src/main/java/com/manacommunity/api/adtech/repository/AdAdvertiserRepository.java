package com.manacommunity.api.adtech.repository;

import com.manacommunity.api.adtech.entity.AdAdvertiserEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AdAdvertiserRepository extends JpaRepository<AdAdvertiserEntity, Long> {
    Optional<AdAdvertiserEntity> findByAdvertiserId(UUID advertiserId);
    List<AdAdvertiserEntity> findAllByOrderByCreatedAtDesc();
}
