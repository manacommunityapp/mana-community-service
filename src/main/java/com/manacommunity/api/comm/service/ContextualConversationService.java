package com.manacommunity.api.comm.service;

import com.manacommunity.api.comm.dto.CommConversationDtos;
import com.manacommunity.api.comm.entity.CommConversation;
import com.manacommunity.api.comm.enums.CommContextType;
import com.manacommunity.api.comm.enums.CommConversationScope;
import com.manacommunity.api.comm.enums.CommConversationType;
import com.manacommunity.api.comm.repository.CommConversationRepository;
import com.manacommunity.api.exception.InvalidInputException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * Centralized contextual conversation hub connecting all 10 Mana modules
 * (Community, Events, Sports, Sports Booking, Mana Fresh, Interiors Marketplace,
 * Education, Vendor Marketplace, HRM, Mana Buddy) to the single CommEngineService.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ContextualConversationService {

    private final CommEngineService commEngineService;
    private final CommConversationRepository conversationRepository;

    @Transactional
    public CommConversationDtos.ConversationView openOrGetContextualThread(
            Long actorUserId,
            CommContextType contextType,
            String contextId,
            String title,
            Long communityId,
            List<Long> participantUserIds) {
        if (contextType == null || contextId == null || contextId.isBlank()) {
            throw new InvalidInputException("contextType and contextId are required");
        }

        CommConversationType convType = switch (contextType) {
            case COMMUNITY -> CommConversationType.COMMUNITY;
            case EVENT -> CommConversationType.EVENT_GROUP;
            case SPORTS, SPORTS_BOOKING -> CommConversationType.SPORTS_GROUP;
            case EDUCATION -> CommConversationType.SCHOOL_GROUP;
            case MANA_FRESH, INTERIORS, VENDOR -> CommConversationType.VENDOR_CUSTOMER;
            case HRM, MANA_BUDDY -> CommConversationType.CONTEXTUAL;
        };

        String cleanTitle = (title != null && !title.isBlank())
                ? title.trim()
                : (contextType.name().replace('_', ' ') + " #" + contextId.trim());

        CommConversationDtos.CreateConversationRequest req = new CommConversationDtos.CreateConversationRequest(
                convType,
                CommConversationScope.SINGLE_COMMUNITY,
                cleanTitle,
                "Contextual thread for " + contextType.name() + " (" + contextId.trim() + ")",
                communityId,
                contextType.name(),
                contextId.trim(),
                false,
                false,
                participantUserIds != null ? participantUserIds : List.of()
        );
        return commEngineService.createConversation(actorUserId, req);
    }

    @Transactional(readOnly = true)
    public Optional<CommConversationDtos.ConversationView> findExistingContextThread(
            Long viewerUserId,
            CommContextType contextType,
            String contextId) {
        if (contextType == null || contextId == null || contextId.isBlank()) {
            return Optional.empty();
        }
        Optional<CommConversation> existing = conversationRepository
                .findFirstByContextTypeAndContextIdAndIsActiveTrue(contextType.name(), contextId.trim());
        return existing.map(conv -> commEngineService.getConversation(viewerUserId, conv.getId()));
    }
}
