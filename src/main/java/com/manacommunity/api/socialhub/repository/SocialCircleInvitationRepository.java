package com.manacommunity.api.socialhub.repository;

import com.manacommunity.api.socialhub.entity.SocialCircleInvitation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SocialCircleInvitationRepository extends JpaRepository<SocialCircleInvitation, Long> {

    Optional<SocialCircleInvitation> findByTokenHash(String tokenHash);

    List<SocialCircleInvitation> findByCircleIdAndStatus(Long circleId, String status);

    List<SocialCircleInvitation> findByInvitedUserIdAndStatus(Long invitedUserId, String status);

    List<SocialCircleInvitation> findByInvitedPhoneAndStatus(String invitedPhone, String status);

    List<SocialCircleInvitation> findByInvitedEmailIgnoreCaseAndStatus(String invitedEmail, String status);

    Optional<SocialCircleInvitation> findByLegacySourceSystemAndLegacySourceId(String sourceSystem, Long sourceId);
}
