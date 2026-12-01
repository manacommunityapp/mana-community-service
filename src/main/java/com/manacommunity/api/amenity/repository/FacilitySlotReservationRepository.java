package com.manacommunity.api.amenity.repository;

import com.manacommunity.api.amenity.entity.FacilitySlotReservation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface FacilitySlotReservationRepository extends JpaRepository<FacilitySlotReservation, Long> {

    List<FacilitySlotReservation> findBySlotIdAndStatus(Long slotId, String status);

    Optional<FacilitySlotReservation> findFirstBySlotIdAndResidentIdAndStatus(
            Long slotId, Long residentId, String status);

    boolean existsBySlotIdAndResidentIdAndStatus(Long slotId, Long residentId, String status);

    long countBySlotIdAndStatus(Long slotId, String status);
}
