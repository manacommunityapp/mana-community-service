package com.manacommunity.api.adtech.repository;

import com.manacommunity.api.adtech.entity.AdPlacementEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AdPlacementRepository extends JpaRepository<AdPlacementEntity, String> {
    List<AdPlacementEntity> findAllByOrderByPlacementIdAsc();
}
