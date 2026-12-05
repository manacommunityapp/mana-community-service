package com.manacommunity.api.noticeboard.service;

import com.manacommunity.api.noticeboard.engine.NoticeEngine;
import com.manacommunity.api.noticeboard.entity.Notice;
import com.manacommunity.api.resident.model.FlatMembership;
import com.manacommunity.api.resident.repository.FlatMembershipRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Works out from a user's flats whether a notice is addressed to them. */
@Component
@RequiredArgsConstructor
public class NoticeAudienceResolver {

    private final NoticeEngine engine;
    private final FlatMembershipRepository membershipRepository;

    public boolean isVisible(Notice notice, AppUser user) {
        return isVisible(notice, user, membershipRepository.findByUserIdWithFlatAndCommunity(user.getId()));
    }

    /** The users among {@code candidates} the notice is addressed to. */
    public List<AppUser> recipients(Notice notice, Long communityId, List<AppUser> candidates) {
        Map<Long, List<FlatMembership>> byUser = membershipRepository.findByCommunityIdWithFlatAndUser(communityId)
                .stream().collect(Collectors.groupingBy(m -> m.getUser().getId()));
        return candidates.stream()
                .filter(user -> isVisible(notice, user, byUser.getOrDefault(user.getId(), List.of())))
                .toList();
    }

    private boolean isVisible(Notice notice, AppUser user, List<FlatMembership> memberships) {
        List<FlatMembership> active = memberships.stream()
                .filter(m -> !"REVOKED".equalsIgnoreCase(m.getAppAccessStatus()))
                .toList();
        boolean owner = active.stream().anyMatch(m -> "OWNER".equalsIgnoreCase(m.getResidentType()));
        boolean tenant = active.stream().anyMatch(m -> "TENANT".equalsIgnoreCase(m.getResidentType()));
        // The engine asks one yes/no question for both audiences; someone with no flat is in neither.
        boolean ownerAnswer = notice.getTargetAudience() == Notice.TargetAudience.TENANTS_ONLY ? !tenant : owner;

        List<String> blocks = new ArrayList<>(Stream.concat(
                        Stream.of(user.getBlock(), user.getTower()),
                        active.stream().filter(m -> m.getFlat() != null).map(m -> m.getFlat().getTowerBlock()))
                .filter(b -> b != null && !b.isBlank())
                .map(String::trim)
                .toList());
        String target = notice.getTargetBlock() == null ? "" : notice.getTargetBlock().trim();
        String block = blocks.stream().filter(target::equalsIgnoreCase).findFirst()
                .orElse(blocks.isEmpty() ? null : blocks.get(0));

        return engine.isUserEligibleForNotice(notice, user, block, ownerAnswer);
    }
}
