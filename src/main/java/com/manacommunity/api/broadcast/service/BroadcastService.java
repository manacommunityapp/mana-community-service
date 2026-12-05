package com.manacommunity.api.broadcast.service;

import com.manacommunity.api.broadcast.dto.SendBroadcastRequest;
import com.manacommunity.api.broadcast.entity.Broadcast;
import com.manacommunity.api.broadcast.repository.BroadcastRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.stereotype.Service;
import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class BroadcastService {

    private final BroadcastRepository broadcastRepository;
    private final ApplicationEventPublisher events;

    public List<Broadcast> getBroadcasts(AppUser user) {
        return broadcastRepository.findByCommunityIdOrderByCreatedAtDesc(user.getCommunity().getId());
    }

    @Transactional
    public Broadcast send(SendBroadcastRequest req, AppUser user) {
        Broadcast broadcast = Broadcast.builder()
                .community(user.getCommunity())
                .createdByUser(user)
                .title(req.getTitle())
                .message(req.getMessage())
                .category(req.getCategory() != null ? req.getCategory() : "GENERAL")
                .priority(req.getPriority() != null ? req.getPriority() : "NORMAL")
                .target(req.getTarget() != null ? req.getTarget() : "ALL")
                .status(req.getScheduledAt() != null ? "SCHEDULED" : "SENT")
                .scheduledAt(req.getScheduledAt() != null ? LocalDateTime.parse(req.getScheduledAt()) : null)
                .build();
        Broadcast saved = broadcastRepository.save(broadcast);
        if ("SENT".equals(saved.getStatus())) {
            publish(saved);
        }
        return saved;
    }

    /** Sends broadcasts whose scheduled time has arrived. */
    @Scheduled(fixedDelayString = "${app.broadcast.schedule-sweep-ms:60000}")
    @Transactional
    public void sendDueBroadcasts() {
        for (Broadcast broadcast : broadcastRepository
                .findByStatusAndScheduledAtLessThanEqual("SCHEDULED", LocalDateTime.now())) {
            broadcast.setStatus("SENT");
            publish(broadcastRepository.save(broadcast));
        }
    }

    private void publish(Broadcast broadcast) {
        events.publishEvent(new BroadcastPublished(broadcast.getId(), broadcast.getCommunity().getId(),
                broadcast.getCreatedByUser() != null ? broadcast.getCreatedByUser().getId() : null,
                broadcast.getTarget(), broadcast.getTitle(), broadcast.getMessage()));
    }

    public void delete(Long id, AppUser user) {
        Broadcast broadcast = broadcastRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Broadcast not found"));
        if (!broadcast.getCommunity().getId().equals(user.getCommunity().getId())) {
            throw new RuntimeException("Not authorized");
        }
        broadcastRepository.delete(broadcast);
    }
}
