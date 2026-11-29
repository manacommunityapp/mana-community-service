package com.manacommunity.api.helpdesk.repository;

import com.manacommunity.api.helpdesk.entity.InspectionChecklist;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface InspectionChecklistRepository extends JpaRepository<InspectionChecklist, Long> {

    List<InspectionChecklist> findByCommunityIdOrderByCreatedAtDesc(Long communityId);

    List<InspectionChecklist> findByTechnicianIdAndStatus(Long technicianId,
                                                           InspectionChecklist.ChecklistStatus status);

    List<InspectionChecklist> findByLinkedTicketId(Long ticketId);
}
