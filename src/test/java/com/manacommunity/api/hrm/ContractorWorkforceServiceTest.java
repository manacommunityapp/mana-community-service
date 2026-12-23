package com.manacommunity.api.hrm;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.hrm.entity.HrContractorAgency;
import com.manacommunity.api.hrm.entity.HrContractorPunch;
import com.manacommunity.api.hrm.entity.HrContractorPunch.Direction;
import com.manacommunity.api.hrm.entity.HrContractorWorker;
import com.manacommunity.api.hrm.entity.HrOrganization;
import com.manacommunity.api.hrm.repository.HrContractorAgencyRepository;
import com.manacommunity.api.hrm.repository.HrContractorPunchRepository;
import com.manacommunity.api.hrm.repository.HrContractorWorkerRepository;
import com.manacommunity.api.hrm.repository.HrOrganizationRepository;
import com.manacommunity.api.hrm.service.ContractorWorkforceService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class ContractorWorkforceServiceTest {

    private final HrContractorAgencyRepository agencies = mock(HrContractorAgencyRepository.class);
    private final HrContractorWorkerRepository workers = mock(HrContractorWorkerRepository.class);
    private final HrContractorPunchRepository punches = mock(HrContractorPunchRepository.class);
    private final HrOrganizationRepository organizations = mock(HrOrganizationRepository.class);
    private final ContractorWorkforceService service =
            new ContractorWorkforceService(agencies, workers, punches, organizations);

    private final List<HrContractorPunch> log = new ArrayList<>();
    private HrContractorAgency agency;
    private HrContractorWorker asha;
    private AppUser guard;
    private AppUser office;

    @BeforeEach
    void setUp() {
        Community community = new Community();
        community.setId(7L);
        guard = new AppUser();
        guard.setId(3L);
        guard.setRole("GUARD");
        guard.setCommunity(community);
        office = new AppUser();
        office.setId(4L);
        office.setRole("COMMUNITY_ADMIN");
        office.setCommunity(community);
        agency = HrContractorAgency.builder().id(1L).organizationId(5L).communityId(7L).agencyName("Clean Co")
                .agencyCode("A1").phone("999").billingRatePerHour(new BigDecimal("100")).build();
        HrContractorWorker worker = HrContractorWorker.builder().id(11L).agency(agency).organizationId(5L)
                .workerCode("W1").fullName("Asha").phone("888").build();
        asha = worker;
        when(agencies.findById(1L)).thenReturn(Optional.of(agency));
        when(workers.save(any())).thenAnswer(call -> call.getArgument(0));
        when(agencies.save(any())).thenAnswer(call -> call.getArgument(0));
        when(agencies.findByCommunityId(7L)).thenReturn(List.of(agency));
        when(agencies.findByOrganizationIdAndIsActiveTrue(5L)).thenReturn(List.of(agency));
        when(workers.findByAgencyId(1L)).thenReturn(List.of(worker));
        when(workers.findById(11L)).thenReturn(Optional.of(worker));
        when(punches.findByCommunityIdAndPunchedAtBetweenOrderByPunchedAtAscIdAsc(any(), any(), any()))
                .thenAnswer(call -> {
                    LocalDateTime from = call.getArgument(1);
                    LocalDateTime to = call.getArgument(2);
                    return log.stream()
                            .filter(p -> !p.getPunchedAt().isBefore(from) && !p.getPunchedAt().isAfter(to))
                            .sorted(Comparator.comparing(HrContractorPunch::getPunchedAt))
                            .toList();
                });
        when(punches.save(any())).thenAnswer(call -> {
            log.add(call.getArgument(0));
            return call.getArgument(0);
        });
    }

    private void organisationOf(long communityId) {
        when(organizations.findById(5L))
                .thenReturn(Optional.of(HrOrganization.builder().id(5L).communityId(communityId).build()));
    }

    private void punched(Direction direction, LocalDateTime at) {
        log.add(HrContractorPunch.builder().communityId(7L).workerId(11L).direction(direction).punchedAt(at)
                .punchedBy(3L).build());
    }

    @Test
    void entryIsRecordedOnceAndShownOnDuty() {
        service.punch(guard, List.of(11L), Direction.IN);
        ContractorWorkforceService.Roster roster = service.punch(guard, List.of(11L, 11L), Direction.IN);

        assertThat(log).hasSize(1);
        assertThat(roster.workers()).singleElement().satisfies(w -> {
            assertThat(w.onDuty()).isTrue();
            assertThat(w.phone()).isNull();
        });
        assertThat(roster.agencies().get(0).activeHeadcount()).isEqualTo(1);
        assertThat(service.punch(guard, List.of(11L), Direction.OUT).workers().get(0).onDuty()).isFalse();
    }

    @Test
    void anotherSocietysWorkerCannotBePunched() {
        agency.setCommunityId(8L);

        assertThatThrownBy(() -> service.punch(guard, List.of(11L), Direction.IN))
                .isInstanceOf(InvalidInputException.class);
        assertThat(log).isEmpty();
    }

    @Test
    void anotherSocietysOrganisationIsRefused() {
        organisationOf(8L);

        assertThatThrownBy(() -> service.agencies(office, 5L)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.hours(office, 5L, YearMonth.of(2026, 11)))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void hoursComeOnlyFromMatchedEntryAndExit() {
        organisationOf(7L);
        punched(Direction.IN, LocalDateTime.of(2026, 11, 2, 9, 0));
        punched(Direction.OUT, LocalDateTime.of(2026, 11, 2, 17, 30));
        punched(Direction.IN, LocalDateTime.of(2026, 11, 3, 9, 0));   // exit never recorded
        punched(Direction.IN, LocalDateTime.of(2026, 11, 30, 22, 0)); // night shift into December
        punched(Direction.OUT, LocalDateTime.of(2026, 12, 1, 6, 0));

        assertThat(service.hours(office, 5L, YearMonth.of(2026, 11))).singleElement().satisfies(h -> {
            assertThat(h.hours()).isEqualByComparingTo("16.50");
            assertThat(h.amount()).isEqualByComparingTo("1650.00");
            assertThat(h.unclosedShifts()).isEqualTo(1);
        });
    }

    // ── Changing the rolls ─────────────────────────────────────────────────

    private ContractorWorkforceService.WorkerUpdateRequest status(String value) {
        return new ContractorWorkforceService.WorkerUpdateRequest(null, null, null, null, null, null, value);
    }

    @Test
    void theOfficeCanCorrectAWorkersDetails() {
        organisationOf(7L);
        var updated = service.updateWorker(office, 5L, 11L, new ContractorWorkforceService.WorkerUpdateRequest(
                "777", "Housekeeping", "Tower B", "Morning", true, true, null));

        assertThat(updated.phone()).isEqualTo("777");
        assertThat(updated.deployedSite()).isEqualTo("Tower B");
        assertThat(updated.kycVerified()).isTrue();
        assertThat(updated.status()).isEqualTo("ACTIVE");
    }

    @Test
    void anInactiveWorkerIsOffTheRollsAndCannotComeIn() {
        organisationOf(7L);
        assertThat(service.updateWorker(office, 5L, 11L, status("inactive")).status()).isEqualTo("INACTIVE");

        assertThat(service.roster(guard).workers()).isEmpty();
        assertThatThrownBy(() -> service.punch(guard, List.of(11L), Direction.IN))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("no longer on the rolls");
        assertThat(service.recordBiometricPunch(7L, 11L, Direction.IN, LocalDateTime.now(), "KIOSK-1")).isEmpty();
        assertThat(log).isEmpty();
    }

    @Test
    void aWorkerOnDutyCannotBeTakenOffTheRolls() {
        organisationOf(7L);
        service.punch(guard, List.of(11L), Direction.IN);

        assertThatThrownBy(() -> service.updateWorker(office, 5L, 11L, status("INACTIVE")))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("on duty");
        assertThat(asha.getStatus()).isEqualTo("ACTIVE");
    }

    @Test
    void onlyActiveOrInactiveIsAStatus() {
        organisationOf(7L);
        assertThatThrownBy(() -> service.updateWorker(office, 5L, 11L, status("FIRED")))
                .isInstanceOf(InvalidInputException.class);
    }

    @Test
    void endingAnAgencyTakesItsWorkersOffTheRolls() {
        organisationOf(7L);
        var ended = service.deactivateAgency(office, 5L, 1L);

        assertThat(ended.isActive()).isFalse();
        assertThat(agency.getIsActive()).isFalse();
        assertThat(asha.getStatus()).isEqualTo("INACTIVE");
    }

    @Test
    void anAgencyWithWorkersInsideCannotBeEnded() {
        organisationOf(7L);
        service.punch(guard, List.of(11L), Direction.IN);

        assertThatThrownBy(() -> service.deactivateAgency(office, 5L, 1L))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("on duty");
        assertThat(agency.getIsActive()).isTrue();
    }

    @Test
    void anotherSocietysWorkerCannotBeChanged() {
        organisationOf(7L);
        agency.setCommunityId(8L);

        assertThatThrownBy(() -> service.updateWorker(office, 5L, 11L, status("INACTIVE")))
                .isInstanceOf(InvalidInputException.class);
        verify(workers, never()).save(any());
    }

    // ── Who may manage contractors ─────────────────────────────────────────

    private void hrRoleInOrg(long orgId, com.manacommunity.api.hrm.enums.HrmRole role) {
        var employees = mock(com.manacommunity.api.hrm.repository.HrEmployeeRepository.class);
        var roles = mock(com.manacommunity.api.hrm.repository.HrEmployeeRoleRepository.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "hrEmployees", employees);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "hrEmployeeRoles", roles);
        var employee = com.manacommunity.api.hrm.entity.HrEmployee.builder().id(70L)
                .organization(HrOrganization.builder().id(orgId).communityId(7L).build())
                .employmentStatus(com.manacommunity.api.hrm.enums.EmploymentStatus.ACTIVE).build();
        when(employees.findByManaUserId(3L)).thenReturn(List.of(employee));
        when(roles.findByEmployeeIdInAndIsActiveTrue(List.of(70L))).thenReturn(role == null ? List.of()
                : List.of(com.manacommunity.api.hrm.entity.HrEmployeeRole.builder().organizationId(orgId).role(role).isActive(true).build()));
    }

    @Test
    void aGuardCannotSeeRatesOrChangeTheRolls() {
        organisationOf(7L);
        assertThatThrownBy(() -> service.agencies(guard, 5L)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.updateWorker(guard, 5L, 11L, status("INACTIVE")))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void thisOrganisationsHrManagerMayManageContractors() {
        organisationOf(7L);
        hrRoleInOrg(5L, com.manacommunity.api.hrm.enums.HrmRole.HR_MANAGER);
        assertThat(service.agencies(guard, 5L)).hasSize(1);
    }

    @Test
    void anOrdinaryEmployeeOrAnotherOrganisationsManagerMayNot() {
        organisationOf(7L);
        hrRoleInOrg(5L, com.manacommunity.api.hrm.enums.HrmRole.EMPLOYEE);
        assertThatThrownBy(() -> service.agencies(guard, 5L)).isInstanceOf(AccessDeniedException.class);

        hrRoleInOrg(6L, com.manacommunity.api.hrm.enums.HrmRole.HR_ADMIN);
        assertThatThrownBy(() -> service.agencies(guard, 5L)).isInstanceOf(AccessDeniedException.class);
    }
}
