package com.manacommunity.api.cpn.repository;

import com.manacommunity.api.cpn.entity.CpnMentorshipBooking;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface CpnMentorshipBookingRepository extends JpaRepository<CpnMentorshipBooking, Long> {
    List<CpnMentorshipBooking> findByMenteeUserIdOrMentorUserIdOrderByCreatedAtDesc(Long menteeUserId, Long mentorUserId);
}
