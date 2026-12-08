package com.manacommunity.api.pet.repository;

import com.manacommunity.api.pet.entity.PetServiceBooking;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PetServiceBookingRepository extends JpaRepository<PetServiceBooking, Long> {
    List<PetServiceBooking> findByUserIdOrderByCreatedAtDesc(Long userId);
}
