package com.manacommunity.api.dailyhelp.repository;

import com.manacommunity.api.dailyhelp.entity.GlobalStaffProfile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface GlobalStaffProfileRepository extends JpaRepository<GlobalStaffProfile, Long> {
    Optional<GlobalStaffProfile> findByStaffUuid(String staffUuid);
    Optional<GlobalStaffProfile> findByPhoneHash(String phoneHash);
}
