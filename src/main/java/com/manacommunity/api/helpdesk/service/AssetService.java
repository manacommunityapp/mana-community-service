package com.manacommunity.api.helpdesk.service;

import com.manacommunity.api.notification.resident.ResidentNoticeRequested;
import com.manacommunity.api.helpdesk.entity.Asset;
import com.manacommunity.api.helpdesk.entity.AssetAmc;
import com.manacommunity.api.helpdesk.repository.AssetAmcRepository;
import com.manacommunity.api.helpdesk.repository.AssetRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.Set;
import java.time.LocalDate;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class AssetService {

    private static final List<String> AMC_REMINDER_ROLES =
            List.of("COMMUNITY_ADMIN", "ADMIN", "ESTATE_MANAGER", "FACILITY_MANAGER");

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.user.repository.AppUserRepository userRepository;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.context.ApplicationEventPublisher events;

    private final AssetRepository assetRepository;
    private final AssetAmcRepository amcRepository;

    @Transactional
    public Asset register(Asset asset) {
        return assetRepository.save(asset);
    }

    @Transactional
    public Asset update(Long id, Asset patch) {
        Asset asset = assetRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Asset not found: " + id));
        if (patch.getName() != null)             asset.setName(patch.getName());
        if (patch.getLocation() != null)         asset.setLocation(patch.getLocation());
        if (patch.getStatus() != null)           asset.setStatus(patch.getStatus());
        if (patch.getWarrantyExpiryDate() != null) asset.setWarrantyExpiryDate(patch.getWarrantyExpiryDate());
        if (patch.getNotes() != null)            asset.setNotes(patch.getNotes());
        return assetRepository.save(asset);
    }

    public List<Asset> listByCommunity(Long communityId) {
        return assetRepository.findByCommunityId(communityId);
    }

    public Asset findByTag(String assetTag) {
        return assetRepository.findByAssetTag(assetTag)
                .orElseThrow(() -> new IllegalArgumentException("No asset found for tag: " + assetTag));
    }

    @Transactional
    public AssetAmc addAmc(Long assetId, AssetAmc amc) {
        Asset asset = assetRepository.findById(assetId)
                .orElseThrow(() -> new IllegalArgumentException("Asset not found: " + assetId));
        amc.setAsset(asset);
        return amcRepository.save(amc);
    }

    public List<AssetAmc> listAmc(Long assetId) {
        return amcRepository.findByAssetId(assetId);
    }

    /** Daily job: marks expired AMCs and logs renewal reminders. */
    @Scheduled(cron = "0 0 8 * * *")
    @Transactional
    public void processAmcExpiryAlerts() {
        LocalDate today = LocalDate.now();

        // Mark newly expired AMCs
        List<AssetAmc> expired = amcRepository.findExpiringSoon(today.minusDays(1));
        for (AssetAmc amc : expired) {
            if (amc.getStatus() == AssetAmc.AmcStatus.ACTIVE) {
                amc.setStatus(AssetAmc.AmcStatus.EXPIRED);
                amcRepository.save(amc);
                log.warn("AMC {} for asset '{}' has expired", amc.getId(), amc.getAsset().getAssetTag());
            }
        }

        // Log renewal reminders
        List<AssetAmc> dueSoon = amcRepository.findExpiringSoon(today.plusDays(30));
        for (AssetAmc amc : dueSoon) {
            if (amc.getStatus() == AssetAmc.AmcStatus.ACTIVE
                    && !amc.getContractEnd().isBefore(today)) {
                long daysLeft = java.time.temporal.ChronoUnit.DAYS.between(today, amc.getContractEnd());
                if (daysLeft <= amc.getRenewalReminderDays()) {
                    sendRenewalReminder(amc, daysLeft, today);
                }
            }
        }
    }

    private void sendRenewalReminder(AssetAmc amc, long daysLeft, LocalDate today) {
        if (amc.getLastReminderSentOn() != null && amc.getLastReminderSentOn().isAfter(today.minusDays(7))) {
            return;
        }
        Long communityId = amc.getAsset().getCommunityId();
        Set<Long> recipients = new LinkedHashSet<>();
        if (userRepository != null && communityId != null) {
            for (String role : AMC_REMINDER_ROLES) {
                userRepository.findByCommunityIdAndUserRoleName(communityId, role)
                        .forEach(user -> recipients.add(user.getId()));
            }
        }
        if (recipients.isEmpty() || events == null) {
            log.warn("AMC for asset '{}' expires in {} days but nobody could be reminded",
                    amc.getAsset().getAssetTag(), daysLeft);
            return;
        }
        String body = "The maintenance contract for " + amc.getAsset().getName() + " with " + amc.getVendorName()
                + " ends on " + amc.getContractEnd() + " (" + daysLeft + " days left).";
        recipients.forEach(userId -> events.publishEvent(new ResidentNoticeRequested(
                userId, communityId, "AMC renewal due", body, "/inventory/assets")));
        amc.setLastReminderSentOn(today);
        amcRepository.save(amc);
    }
}
