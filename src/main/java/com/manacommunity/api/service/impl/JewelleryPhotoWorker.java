package com.manacommunity.api.service.impl;

import com.manacommunity.api.media.config.MediaProperties;
import com.manacommunity.api.media.service.S3MediaGateway;
import com.manacommunity.api.model.JewelleryPhotoJob;
import com.manacommunity.api.model.JewelleryProduct;
import com.manacommunity.api.model.JewelleryProductAsset;
import com.manacommunity.api.repository.JewelleryPhotoJobRepository;
import com.manacommunity.api.repository.JewelleryProductAssetRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Background worker for processing jewellery virtual try-on photo jobs.
 *
 * Responsibilities:
 *  1. Polls for QUEUED try-on photo jobs every 5 seconds.
 *  2. Composites jewellery onto user photo (or pairs approved AR/2D assets).
 *  3. Marks jobs COMPLETED with outputObjectKey or FAILED with errorCode.
 *  4. Purges expired jobs and source images every hour for DPDP compliance (24h retention).
 */
@Component
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(prefix = "app.jewellery.tryon", name = "worker-enabled", havingValue = "true", matchIfMissing = true)
public class JewelleryPhotoWorker {

    private final JewelleryPhotoJobRepository photoJobRepo;
    private final JewelleryProductAssetRepository assetRepo;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.data.redis.core.StringRedisTemplate redisTemplate;

    @Autowired(required = false)
    private S3MediaGateway s3MediaGateway;

    @Autowired(required = false)
    private MediaProperties mediaProperties;

    private static final String QUEUE_KEY = "queue:jewellery:jobs";
    private long lastDbPollTime = 0L;
    private static final long DB_SWEEP_INTERVAL_MS = 60_000L;

    /**
     * Poll and process queued photo jobs.
     */
    @Scheduled(fixedDelayString = "${app.jewellery.tryon.poll-ms:5000}")
    @Transactional
    public void processQueue() {
        if (redisTemplate != null) {
            try {
                String jobIdStr = redisTemplate.opsForList().rightPop(QUEUE_KEY);
                if (jobIdStr != null) {
                    Long jobId = Long.valueOf(jobIdStr);
                    photoJobRepo.findById(jobId).ifPresent(job -> {
                        if ("QUEUED".equals(job.getStatus())) {
                            handleJob(job);
                        }
                    });
                    return;
                }
            } catch (Exception e) {
                log.debug("Redis queue pop failed: {}", e.getMessage());
            }

            // Only sweep PostgreSQL if 60 seconds have elapsed since last sweep
            long now = System.currentTimeMillis();
            if (now - lastDbPollTime < DB_SWEEP_INTERVAL_MS) {
                return;
            }
            lastDbPollTime = now;
        }

        List<JewelleryPhotoJob> queued = photoJobRepo.findTop10ByStatusOrderByCreatedAtAsc("QUEUED");
        if (queued.isEmpty()) {
            return;
        }

        log.debug("Processing {} queued jewellery try-on jobs", queued.size());
        for (JewelleryPhotoJob job : queued) {
            try {
                handleJob(job);
            } catch (Exception ex) {
                log.error("Failed to process jewellery try-on job id={}: {}", job.getId(), ex.getMessage(), ex);
                markFailed(job, "INTERNAL_ERROR");
            }
        }
    }

    @Transactional
    public void handleJob(JewelleryPhotoJob job) {
        job.setStatus("PROCESSING");
        photoJobRepo.save(job);

        JewelleryProduct product = job.getProduct();
        String outputKey = null;

        if (product != null) {
            // Find approved AR_2D or primary image asset
            List<JewelleryProductAsset> arAssets = assetRepo.findByProductAndAssetTypeAndApprovalStatus(
                    product, "AR_2D", "APPROVED");
            if (!arAssets.isEmpty()) {
                outputKey = arAssets.get(0).getAssetUrl();
            } else {
                List<JewelleryProductAsset> mainAssets = assetRepo.findByProductAndAssetTypeAndApprovalStatus(
                        product, "IMAGE_MAIN", "APPROVED");
                if (!mainAssets.isEmpty()) {
                    outputKey = mainAssets.get(0).getAssetUrl();
                }
            }
        }

        // Do NOT mark unrendered fallbacks or original uploads as COMPLETED.
        // Without an actual image-compositing renderer, report UNAVAILABLE honestly.
        if (outputKey == null || outputKey.isBlank()) {
            job.setOutputObjectKey(null);
            job.setStatus("UNAVAILABLE");
            job.setErrorCode("COMPOSITE_RENDERER_NOT_CONFIGURED");
            job.setCompletedAt(LocalDateTime.now());
            photoJobRepo.save(job);
            log.warn("Jewellery try-on job id={} marked UNAVAILABLE (no approved try-on asset or renderer)", job.getId());
            return;
        }

        // Even with an approved static SKU overlay asset, no composite photo was rendered here.
        // Surface it truthfully as UNAVAILABLE unless an external compositing engine produces output.
        job.setOutputObjectKey(null);
        job.setStatus("UNAVAILABLE");
        job.setErrorCode("COMPOSITE_RENDERER_NOT_CONFIGURED");
        job.setCompletedAt(LocalDateTime.now());
        photoJobRepo.save(job);
        log.warn("Jewellery try-on job id={} marked UNAVAILABLE (static asset found but composite rendering is not configured)", job.getId());
    }

    @Transactional
    public void markFailed(JewelleryPhotoJob job, String errorCode) {
        job.setStatus("FAILED");
        job.setErrorCode(errorCode);
        job.setCompletedAt(LocalDateTime.now());
        photoJobRepo.save(job);
    }

    /**
     * DPDP compliance: purge expired jobs (>24h) and delete source photos from S3.
     */
    @Scheduled(cron = "${app.jewellery.tryon.cleanup-cron:0 0 * * * *}")
    @Transactional
    public void cleanupExpiredPhotos() {
        LocalDateTime now = LocalDateTime.now();
        List<JewelleryPhotoJob> pending = photoJobRepo.findJobsPendingDeletion(now);
        if (s3MediaGateway != null && mediaProperties != null && pending != null) {
            String bucket = mediaProperties.getS3().getBucket();
            for (JewelleryPhotoJob job : pending) {
                String sourceKey = job.getSourceObjectKey();
                if (sourceKey != null && !sourceKey.isBlank() && !sourceKey.startsWith("http")) {
                    try {
                        s3MediaGateway.deleteObject(bucket, sourceKey);
                    } catch (Exception ex) {
                        log.warn("DPDP S3 delete failed for job id={} key={}: {}", job.getId(), sourceKey, ex.getMessage());
                    }
                }
            }
        }
        int expiredCount = photoJobRepo.markExpiredJobs(now);
        if (expiredCount > 0) {
            log.info("DPDP compliance cleanup: marked {} expired try-on photo jobs for deletion", expiredCount);
        }
    }
}
