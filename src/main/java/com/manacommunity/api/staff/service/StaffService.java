package com.manacommunity.api.staff.service;

import com.manacommunity.api.staff.entity.Staff;
import com.manacommunity.api.staff.entity.StaffAssignment;
import com.manacommunity.api.staff.enums.StaffCategory;
import com.manacommunity.api.staff.enums.StaffStatus;
import com.manacommunity.api.staff.repository.StaffAssignmentRepository;
import com.manacommunity.api.staff.repository.StaffRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class StaffService {

    private final StaffRepository staffRepository;
    private final StaffAssignmentRepository assignmentRepository;

    @Transactional
    public Staff enroll(Staff staff) {
        return staffRepository.save(staff);
    }

    @Transactional
    public Staff updateStatus(Long staffId, StaffStatus status) {
        Staff staff = staffRepository.findById(staffId)
                .orElseThrow(() -> new IllegalArgumentException("Staff not found: " + staffId));
        staff.setStatus(status);
        return staffRepository.save(staff);
    }

    public List<Staff> getByCommunity(Long communityId) {
        return staffRepository.findByCommunityIdAndStatus(communityId, StaffStatus.ACTIVE);
    }

    public List<Staff> getByCategory(Long communityId, StaffCategory category) {
        return staffRepository.findByCommunityIdAndCategory(communityId, category);
    }

    public Optional<Staff> findByEmployeeCode(String code) {
        return staffRepository.findByEmployeeCode(code);
    }

    @Transactional
    public StaffAssignment assign(Long staffId, Long communityId, String role,
                                   Long shiftDefinitionId, LocalDate startDate, boolean isPrimary) {
        StaffAssignment assignment = new StaffAssignment();
        assignment.setStaffId(staffId);
        assignment.setCommunityId(communityId);
        assignment.setRole(role);
        assignment.setShiftDefinitionId(shiftDefinitionId);
        assignment.setStartDate(startDate);
        assignment.setPrimary(isPrimary);
        assignment.setActive(true);
        return assignmentRepository.save(assignment);
    }

    @Transactional
    public void deactivateAssignment(Long assignmentId, LocalDate endDate) {
        assignmentRepository.findById(assignmentId).ifPresent(a -> {
            a.setActive(false);
            a.setEndDate(endDate);
            assignmentRepository.save(a);
        });
    }
}
