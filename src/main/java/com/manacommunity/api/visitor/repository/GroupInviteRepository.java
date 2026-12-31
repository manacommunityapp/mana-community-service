package com.manacommunity.api.visitor.repository;

import com.manacommunity.api.visitor.entity.GroupInvite;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface GroupInviteRepository extends JpaRepository<GroupInvite, Long> {
    /** With their guests, so the list can be shown. */
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = "guests")
    List<GroupInvite> findByHostIdOrderByCreatedAtDesc(Long hostId);
    Optional<GroupInvite> findByPassCode(String passCode);
}
