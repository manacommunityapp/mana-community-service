package com.manacommunity.api.dailyhelp.repository;

import com.manacommunity.api.dailyhelp.entity.SocietyStaffAffiliation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SocietyStaffAffiliationRepository extends JpaRepository<SocietyStaffAffiliation, Long> {
    Optional<SocietyStaffAffiliation> findByCommunityIdAndStaffProfile_Id(Long communityId, Long staffId);
    Optional<SocietyStaffAffiliation> findByCommunityIdAndStaffProfile_StaffUuid(Long communityId, String staffUuid);
    List<SocietyStaffAffiliation> findByStaffProfile_StaffUuid(String staffUuid);
}
