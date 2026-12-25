package com.manacommunity.api.wellnessbasket.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.wellnessbasket.dto.WellnessClusterDto;
import com.manacommunity.api.wellnessbasket.entity.WellnessCommunityCluster;
import com.manacommunity.api.wellnessbasket.repository.WellnessCommunityClusterRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class WellnessClusterService {

    private final WellnessCommunityClusterRepository clusterRepository;

    @Transactional
    public WellnessCommunityCluster getOrCreateCluster(Community community, String block) {
        if (community == null) {
            return getOrCreateCluster(null, null, null, block);
        }
        return getOrCreateCluster(community.getId(), community.getName(), community.getCity(), block);
    }

    @Transactional
    public WellnessCommunityCluster getOrCreateCluster(String societyName, String city, String block) {
        return getOrCreateCluster(null, societyName, city, block);
    }

    private WellnessCommunityCluster getOrCreateCluster(Long communityId, String societyName, String city, String block) {
        String effectiveSociety = (societyName != null && !societyName.isBlank()) ? societyName.trim() : "Mana Premiere Residences";
        Optional<WellnessCommunityCluster> existing = communityId != null
                ? clusterRepository.findByCommunityId(communityId)
                : Optional.empty();
        if (existing.isEmpty()) {
            existing = clusterRepository.findBySocietyNameIgnoreCase(effectiveSociety);
        }
        return existing.map(cluster -> {
            if (communityId != null && cluster.getCommunityId() == null) {
                cluster.setCommunityId(communityId);
                return clusterRepository.save(cluster);
            }
            return cluster;
        }).orElseGet(() -> {
            WellnessCommunityCluster cluster = new WellnessCommunityCluster();
            cluster.setCommunityId(communityId);
            cluster.setSocietyName(effectiveSociety);
            cluster.setCity(city != null && !city.isBlank() ? city.trim() : "Hyderabad");
            cluster.setBlock(block);
            cluster.setStatus("PENDING");
            cluster.setCurrentSubscriberCount(0);
            cluster.setActivationThreshold(15);
            cluster.setMaxCapacity(80);
            cluster.setDeliveryStartTime(LocalTime.of(6, 0));
            cluster.setDeliveryEndTime(LocalTime.of(8, 0));
            WellnessCommunityCluster saved = clusterRepository.save(cluster);
            log.info("Created new delivery cluster {} for society '{}'", saved.getId(), effectiveSociety);
            return saved;
        });
    }

    @Transactional
    public void incrementSubscriberCount(Long clusterId) {
        if (clusterId == null) return;
        clusterRepository.findById(clusterId).ifPresent(cluster -> {
            int newCount = cluster.getCurrentSubscriberCount() + 1;
            cluster.setCurrentSubscriberCount(newCount);
            if ("PENDING".equals(cluster.getStatus()) && newCount >= cluster.getActivationThreshold()) {
                cluster.setStatus("ACTIVE");
                log.info("Cluster {} for '{}' REACHED threshold ({}) and is now ACTIVE!",
                        cluster.getId(), cluster.getSocietyName(), newCount);
            }
            clusterRepository.save(cluster);
        });
    }

    @Transactional
    public void decrementSubscriberCount(Long clusterId) {
        if (clusterId == null) return;
        clusterRepository.findById(clusterId).ifPresent(cluster -> {
            int newCount = Math.max(0, cluster.getCurrentSubscriberCount() - 1);
            cluster.setCurrentSubscriberCount(newCount);
            clusterRepository.save(cluster);
        });
    }

    public List<WellnessClusterDto> getAllClusters() {
        return getAllClustersForCaller();
    }

    public List<WellnessClusterDto> getAllClustersForCaller() {
        List<WellnessCommunityCluster> all = clusterRepository.findAll();
        if (AccessRules.isCallersSociety(null)) {
            return all.stream().map(this::toDto).toList();
        }
        return all.stream()
                .filter(c -> AccessRules.isCallersSociety(c.getCommunityId()))
                .map(this::toDto)
                .toList();
    }

    public Optional<WellnessClusterDto> getClusterBySociety(String societyName) {
        return clusterRepository.findBySocietyNameIgnoreCase(societyName)
                .filter(c -> AccessRules.isCallersSociety(c.getCommunityId()))
                .map(this::toDto);
    }

    public WellnessClusterDto getClusterById(Long clusterId) {
        WellnessCommunityCluster cluster = clusterRepository.findById(clusterId)
                .orElseThrow(() -> new ResourceNotFoundException("WellnessCommunityCluster", clusterId));
        AccessRules.requireCallersSociety(cluster.getCommunityId(), "WellnessCommunityCluster");
        return toDto(cluster);
    }

    @Transactional
    public WellnessClusterDto updateClusterStatus(Long clusterId, String status) {
        WellnessCommunityCluster cluster = clusterRepository.findById(clusterId)
                .orElseThrow(() -> new ResourceNotFoundException("WellnessCommunityCluster", clusterId));
        AccessRules.requireCallersSociety(cluster.getCommunityId(), "WellnessCommunityCluster");
        cluster.setStatus(status.toUpperCase());
        return toDto(clusterRepository.save(cluster));
    }

    public WellnessClusterDto toDto(WellnessCommunityCluster cluster) {
        boolean isActivated = "ACTIVE".equalsIgnoreCase(cluster.getStatus()) ||
                cluster.getCurrentSubscriberCount() >= cluster.getActivationThreshold();
        int needed = Math.max(0, cluster.getActivationThreshold() - cluster.getCurrentSubscriberCount());

        return WellnessClusterDto.builder()
                .id(cluster.getId())
                .communityId(cluster.getCommunityId())
                .societyName(cluster.getSocietyName())
                .block(cluster.getBlock())
                .city(cluster.getCity())
                .lat(cluster.getLat())
                .lng(cluster.getLng())
                .status(cluster.getStatus())
                .currentSubscriberCount(cluster.getCurrentSubscriberCount())
                .activationThreshold(cluster.getActivationThreshold())
                .maxCapacity(cluster.getMaxCapacity())
                .deliveryStartTime(cluster.getDeliveryStartTime())
                .deliveryEndTime(cluster.getDeliveryEndTime())
                .isActivated(isActivated)
                .subscribersNeededForActivation(needed)
                .build();
    }
}
