package com.manacommunity.api.homeservice.service;

import com.manacommunity.api.homeservice.dto.HomeServiceChatMessageRequest;
import com.manacommunity.api.homeservice.model.entity.ContextualChatMessageEntity;
import com.manacommunity.api.homeservice.repository.ContextualChatMessageRepository;
import com.manacommunity.api.homeservice.repository.HomeServiceBookingRepository;
import com.manacommunity.api.homeservice.repository.HomeServiceWorkerRepository;
import com.manacommunity.api.config.tenant.TenantContext;
import com.manacommunity.api.user.model.AppUser;
import org.springframework.security.access.AccessDeniedException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service("homeServiceContextualChatService")
@RequiredArgsConstructor
public class HomeServiceContextualChatService {
    private final ContextualChatMessageRepository chatRepository;
    private final HomeServiceBookingRepository bookingRepository;
    private final HomeServiceWorkerRepository workerRepository;

    @Transactional
    public ContextualChatMessageEntity sendMessage(HomeServiceChatMessageRequest req, AppUser actor) {
        var booking = bookingRepository.findById(req.getBookingId())
                .orElseThrow(() -> new com.manacommunity.api.homeservice.exception.HomeServiceNotFoundException("Booking not found."));
        if (!String.valueOf(TenantContext.requireCommunityId()).equals(booking.getCommunityId())
                || !booking.getWorkerId().equals(req.getWorkerId())) throw new AccessDeniedException("Chat booking is outside the active community.");
        var worker = workerRepository.findById(booking.getWorkerId()).orElse(null);
        boolean resident = String.valueOf(actor.getId()).equals(booking.getResidentUserId());
        boolean assignedWorker = worker != null && String.valueOf(actor.getId()).equals(worker.getUserId())
                && booking.getCommunityId().equals(worker.getCommunityId());
        if (!resident && !assignedWorker) throw new AccessDeniedException("Only booking participants can send messages.");
        if (req.getMessageText() == null || req.getMessageText().isBlank() || req.getMessageText().length() > 5000) throw new IllegalArgumentException("Message must contain 1 to 5000 characters.");
        ContextualChatMessageEntity msg = ContextualChatMessageEntity.builder()
                .id(UUID.randomUUID().toString())
                .bookingId(booking.getId())
                .workerId(booking.getWorkerId())
                .residentUserId(booking.getResidentUserId())
                .senderType(resident ? com.manacommunity.api.homeservice.model.enums.HomeServiceSenderType.RESIDENT : com.manacommunity.api.homeservice.model.enums.HomeServiceSenderType.WORKER)
                .senderName(actor.getName())
                .messageText(req.getMessageText().trim())
                .createdAt(LocalDateTime.now())
                .build();
        return chatRepository.save(msg);
    }

    public List<ContextualChatMessageEntity> getChatHistory(String workerId, String residentUserId, AppUser actor) {
        String communityId = String.valueOf(TenantContext.requireCommunityId());
        var worker = workerRepository.findById(workerId)
                .orElseThrow(() -> new com.manacommunity.api.homeservice.exception.HomeServiceNotFoundException("Worker not found."));
        if (!communityId.equals(worker.getCommunityId())) throw new AccessDeniedException("Worker is outside the active community.");
        boolean resident = String.valueOf(actor.getId()).equals(residentUserId);
        boolean assignedWorker = String.valueOf(actor.getId()).equals(worker.getUserId());
        boolean hasBooking = bookingRepository.findByWorkerIdAndCommunityIdOrderByCreatedAtDesc(workerId, communityId).stream()
                .anyMatch(booking -> residentUserId.equals(booking.getResidentUserId()));
        if (!hasBooking || (!resident && !assignedWorker)) throw new AccessDeniedException("Only chat participants can view messages.");
        return chatRepository.findByWorkerIdAndResidentUserIdOrderByCreatedAtAsc(workerId, residentUserId);
    }
}
