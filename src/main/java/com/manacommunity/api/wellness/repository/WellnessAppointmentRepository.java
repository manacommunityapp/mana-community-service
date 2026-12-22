package com.manacommunity.api.wellness.repository;

import com.manacommunity.api.wellness.entity.WellnessAppointment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface WellnessAppointmentRepository extends JpaRepository<WellnessAppointment, Long> {
    List<WellnessAppointment> findByProviderIdAndApptDateAndStatusNot(Long providerId, LocalDate date, String status);

    List<WellnessAppointment> findByUserIdOrderByApptDateDescTimeSlotDesc(Long userId);
}
