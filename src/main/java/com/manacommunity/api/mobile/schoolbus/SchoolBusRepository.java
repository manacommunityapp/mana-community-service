package com.manacommunity.api.mobile.schoolbus;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface SchoolBusRepository extends JpaRepository<SchoolBus, Long> {
    java.util.Optional<SchoolBus> findByIdAndCommunityId(Long id, Long communityId);
    List<SchoolBus> findByCommunityIdOrderBySchoolName(Long communityId);
    List<SchoolBus> findByCommunityIdAndSchoolNameContainingIgnoreCase(Long communityId, String schoolName);

    /** Buses whose driver or attendant phone ends in these digits; callers compare the full last ten digits. */
    @Query("SELECT b FROM SchoolBus b WHERE b.driverPhone LIKE CONCAT('%', :lastDigits) OR b.attendantPhone LIKE CONCAT('%', :lastDigits)")
    List<SchoolBus> findByCrewPhoneEnding(@Param("lastDigits") String lastDigits);

    boolean existsByCommunityIdAndBusNumberIgnoreCase(Long communityId, String busNumber);
}
