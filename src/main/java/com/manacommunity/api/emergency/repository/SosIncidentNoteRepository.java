package com.manacommunity.api.emergency.repository;

import com.manacommunity.api.emergency.entity.SosIncidentNote;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SosIncidentNoteRepository extends JpaRepository<SosIncidentNote, Long> {
    List<SosIncidentNote> findByIncidentIdOrderByCreatedAtAsc(Long incidentId);
}
