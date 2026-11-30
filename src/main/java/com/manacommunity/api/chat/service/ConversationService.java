package com.manacommunity.api.chat.service;
import com.manacommunity.api.chat.entity.Conversation;
import com.manacommunity.api.chat.entity.ConversationMember;
import com.manacommunity.api.chat.enums.ConversationType;
import com.manacommunity.api.chat.repository.ConversationMemberRepository;
import com.manacommunity.api.chat.repository.ConversationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
@Service
@RequiredArgsConstructor
public class ConversationService {
    private final ConversationRepository conversationRepository;
    private final ConversationMemberRepository memberRepository;
    @Transactional
    public Conversation createDirect(Long communityId, Long userA, Long userB) {
        Conversation conv = new Conversation();
        conv.setCommunityId(communityId);
        conv.setType(ConversationType.DIRECT);
        conv = conversationRepository.save(conv);
        addMember(conv.getId(), userA, "MEMBER");
        addMember(conv.getId(), userB, "MEMBER");
        return conv;
    }
    @Transactional
    public Conversation createGroup(Long communityId, ConversationType type, String name, Long createdBy, List<Long> memberIds) {
        Conversation conv = new Conversation();
        conv.setCommunityId(communityId);
        conv.setType(type);
        conv.setName(name);
        conv = conversationRepository.save(conv);
        addMember(conv.getId(), createdBy, "ADMIN");
        for (Long uid : memberIds) addMember(conv.getId(), uid, "MEMBER");
        return conv;
    }
    @Transactional
    public void addMember(Long conversationId, Long userId, String role) {
        if (memberRepository.existsByConversationIdAndUserIdAndIsActiveTrue(conversationId, userId)) return;
        ConversationMember m = new ConversationMember();
        m.setConversationId(conversationId);
        m.setUserId(userId);
        m.setRole(role);
        memberRepository.save(m);
    }
    public List<Conversation> getUserConversations(Long userId) {
        return conversationRepository.findByMemberUserId(userId);
    }
    public List<ConversationMember> getMembers(Long conversationId) {
        return memberRepository.findByConversationIdAndIsActiveTrue(conversationId);
    }
}
