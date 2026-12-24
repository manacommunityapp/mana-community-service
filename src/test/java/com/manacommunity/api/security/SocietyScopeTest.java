package com.manacommunity.api.security;

import com.manacommunity.api.communityops.move.MoveChecklistCompletionRepository;
import com.manacommunity.api.communityops.move.MoveChecklistItemRepository;
import com.manacommunity.api.communityops.move.MoveRequest;
import com.manacommunity.api.communityops.move.MoveRequestController;
import com.manacommunity.api.communityops.move.MoveRequestRepository;
import com.manacommunity.api.communityops.move.MoveRequestService;
import com.manacommunity.api.communityops.move.MoveStatus;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.kyc.entity.KycVerificationRequest;
import com.manacommunity.api.kyc.repository.KycVerificationRequestRepository;
import com.manacommunity.api.kyc.service.KycApiClient;
import com.manacommunity.api.kyc.service.KycIdNumberProtector;
import com.manacommunity.api.kyc.service.KycVerificationService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.ContentReport;
import com.manacommunity.api.repository.AnnouncementRepository;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.repository.ContentReportRepository;
import com.manacommunity.api.resident.dto.AddAdultMemberRequest;
import com.manacommunity.api.resident.model.CommunityFlat;
import com.manacommunity.api.resident.model.FlatDependentMember;
import com.manacommunity.api.resident.model.FlatMembership;
import com.manacommunity.api.resident.repository.CommunityFlatRepository;
import com.manacommunity.api.resident.repository.FlatDependentMemberRepository;
import com.manacommunity.api.resident.repository.FlatMembershipRepository;
import com.manacommunity.api.resident.service.impl.ResidentOnboardingServiceImpl;
import com.manacommunity.api.service.FieldEncryptionService;
import com.manacommunity.api.service.impl.AdminServiceImpl;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.repository.FamilyMemberRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Records are changed by the people and the office of the society they belong to. */
class SocietyScopeTest {

    private static final long OURS = 7L;
    private static final long THEIRS = 8L;
    private static final long RESIDENT = 50L;

    private final KycVerificationRequestRepository checks = mock(KycVerificationRequestRepository.class);
    private final KycVerificationService kyc = new KycVerificationService(checks, mock(KycApiClient.class),
            mock(KycIdNumberProtector.class));

    private final MoveRequestRepository moves = mock(MoveRequestRepository.class);
    private final MoveChecklistCompletionRepository completions = mock(MoveChecklistCompletionRepository.class);
    private final MoveRequestService moveService = new MoveRequestService(moves, mock(MoveChecklistItemRepository.class),
            completions);

    private final ContentReportRepository reports = mock(ContentReportRepository.class);
    private final AdminServiceImpl adminService = new AdminServiceImpl(null, null, reports,
            mock(AnnouncementRepository.class), mock(CommunityRepository.class), null, null);

    private final CommunityFlatRepository flats = mock(CommunityFlatRepository.class);
    private final FlatMembershipRepository memberships = mock(FlatMembershipRepository.class);
    private final FlatDependentMemberRepository dependents = mock(FlatDependentMemberRepository.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final ResidentOnboardingServiceImpl households = new ResidentOnboardingServiceImpl(flats, memberships,
            dependents, users, mock(CommunityRepository.class), mock(FamilyMemberRepository.class),
            mock(FieldEncryptionService.class));

    @BeforeEach
    void saveReturnsTheRecord() {
        when(checks.save(any())).thenAnswer(call -> call.getArgument(0));
        when(moves.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void identityChecksAreDecidedByTheirOwnSociety() {
        when(checks.findById(1L)).thenReturn(Optional.of(check(OURS)));
        when(checks.findById(2L)).thenReturn(Optional.of(check(THEIRS)));

        signIn(1L, OURS, "ROLE_ADMIN");
        assertThat(kyc.approveManualKyc(1L, 1L).getStatus()).isEqualTo("VERIFIED");
        assertThat(kyc.rejectKyc(1L, 1L, "Blurred").getStatus()).isEqualTo("REJECTED");
        assertThatThrownBy(() -> kyc.approveManualKyc(2L, 1L)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> kyc.rejectKyc(2L, 1L, "No")).isInstanceOf(ResourceNotFoundException.class);

        signIn(1L, OURS, "ROLE_SUPER_ADMIN");
        assertThat(kyc.approveManualKyc(2L, 1L).getStatus()).isEqualTo("VERIFIED");
    }

    @Test
    void moveRequestsAreHandledByTheirOwnSociety() {
        when(moves.findById(1L)).thenReturn(Optional.of(move(OURS)));
        when(moves.findById(2L)).thenReturn(Optional.of(move(THEIRS)));

        signIn(1L, OURS, "ROLE_ADMIN");
        assertThat(moveService.approve(1L, 1L, null).getStatus()).isEqualTo(MoveStatus.APPROVED);
        assertThat(moveService.reject(1L, 1L, null).getStatus()).isEqualTo(MoveStatus.REJECTED);
        assertThat(moveService.issueNoc(1L, 1L).isNocIssued()).isTrue();
        moveService.updateChecklist(1L, 5L, true, 1L, null);
        verify(completions).save(any());

        assertThatThrownBy(() -> moveService.approve(2L, 1L, null)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> moveService.reject(2L, 1L, null)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> moveService.issueNoc(2L, 1L)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> moveService.updateChecklist(2L, 5L, true, 1L, null))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> moveService.getChecklist(2L)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void aMoveChecklistIsShownToItsResidentAndTheOffice() {
        when(moves.findById(1L)).thenReturn(Optional.of(move(OURS)));

        signIn(RESIDENT, OURS, "ROLE_USER");
        assertThat(moveService.getChecklist(1L)).isEmpty();
        signIn(1L, OURS, "ROLE_ADMIN");
        assertThat(moveService.getChecklist(1L)).isEmpty();
        signIn(51L, OURS, "ROLE_USER");
        assertThatThrownBy(() -> moveService.getChecklist(1L)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void decidingAMoveNeedsAnOfficeRole() {
        for (String action : List.of("approve", "reject", "updateChecklist", "issueNoc")) {
            PreAuthorize rule = Arrays.stream(MoveRequestController.class.getDeclaredMethods())
                    .filter(method -> method.getName().equals(action)).findFirst().orElseThrow()
                    .getAnnotation(PreAuthorize.class);
            assertThat(rule).as(action).isNotNull();
            assertThat(rule.value()).as(action).startsWith("hasAnyRole(").contains("'ADMIN'").doesNotContain("USER", "RESIDENT");
        }
    }

    @Test
    void reportsAreClosedByTheirOwnSociety() {
        ContentReport ours = report(OURS);
        ContentReport theirs = report(THEIRS);
        when(reports.findById(1L)).thenReturn(Optional.of(ours));
        when(reports.findById(2L)).thenReturn(Optional.of(theirs));
        AppUser admin = user(1L, OURS, "ADMIN");

        adminService.resolveReport(admin, 1L);
        assertThat(ours.getStatus()).isEqualTo("RESOLVED");
        adminService.dismissReport(admin, 1L);
        assertThat(ours.getStatus()).isEqualTo("DISMISSED");

        assertThatThrownBy(() -> adminService.resolveReport(admin, 2L)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> adminService.dismissReport(admin, 2L)).isInstanceOf(ResourceNotFoundException.class);
        assertThat(theirs.getReviewedBy()).isNull();

        adminService.resolveReport(user(2L, OURS, "SUPER_ADMIN"), 2L);
        assertThat(theirs.getStatus()).isEqualTo("RESOLVED");
    }

    @Test
    void aHouseholdIsChangedByItsMembersAndTheirAdministrator() {
        CommunityFlat flat = flat();
        AppUser member = user(RESIDENT, OURS, "USER");
        AppUser former = user(52L, OURS, "USER");
        belongs(member, flat, "FULL_ACCESS");
        belongs(former, flat, "REVOKED");

        for (AppUser allowed : List.of(member, user(1L, OURS, "ADMIN"), user(2L, THEIRS, "SUPER_ADMIN"))) {
            FlatDependentMember child = dependent(flat);
            households.removeDependent(3L, allowed);
            assertThat(child.getStatus()).isEqualTo("INACTIVE");
            FlatMembership adult = adult(flat);
            households.removeAdultMember(4L, allowed);
            assertThat(adult.getAppAccessStatus()).isEqualTo("REVOKED");
            assertThat(households.getFamilyRoster(flat.getId(), allowed).getFlatId()).isEqualTo(flat.getId());
        }
        for (AppUser refused : List.of(user(51L, OURS, "USER"), user(3L, THEIRS, "ADMIN"), former)) {
            FlatDependentMember child = dependent(flat);
            assertForbidden(() -> households.removeDependent(3L, refused));
            assertThat(child.getStatus()).isEqualTo("ACTIVE");
            FlatMembership adult = adult(flat);
            assertForbidden(() -> households.removeAdultMember(4L, refused));
            assertThat(adult.getAppAccessStatus()).isEqualTo("FULL_ACCESS");
            assertForbidden(() -> households.getFamilyRoster(flat.getId(), refused));
            AddAdultMemberRequest request = mock(AddAdultMemberRequest.class);
            when(request.getFlatId()).thenReturn(flat.getId());
            when(request.getPhone()).thenReturn("9000000000");
            assertForbidden(() -> households.addAdultMember(request, refused));
        }
        verify(users, never()).save(any());
    }

    private static void assertForbidden(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ResponseStatusException.class,
                refused -> assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    private CommunityFlat flat() {
        CommunityFlat flat = CommunityFlat.builder().id(20L).community(society(OURS)).towerBlock("A").flatNumber("101").build();
        when(flats.findById(20L)).thenReturn(Optional.of(flat));
        return flat;
    }

    private void belongs(AppUser user, CommunityFlat flat, String access) {
        when(memberships.findByUserIdAndFlatId(user.getId(), flat.getId())).thenReturn(Optional.of(
                FlatMembership.builder().user(user).flat(flat).appAccessStatus(access).build()));
    }

    private FlatDependentMember dependent(CommunityFlat flat) {
        FlatDependentMember child = FlatDependentMember.builder().id(3L).flat(flat).status("ACTIVE").build();
        when(dependents.findById(3L)).thenReturn(Optional.of(child));
        return child;
    }

    private FlatMembership adult(CommunityFlat flat) {
        FlatMembership adult = FlatMembership.builder().id(4L).flat(flat).user(user(60L, OURS, "USER"))
                .isPrimaryResident(false).appAccessStatus("FULL_ACCESS").build();
        when(memberships.findById(4L)).thenReturn(Optional.of(adult));
        return adult;
    }

    private static KycVerificationRequest check(long society) {
        return KycVerificationRequest.builder().communityId(society).residentId(RESIDENT).status("PENDING").build();
    }

    private static MoveRequest move(long society) {
        return MoveRequest.builder().communityId(society).residentUserId(RESIDENT).status(MoveStatus.REQUESTED).build();
    }

    private static ContentReport report(long society) {
        return ContentReport.builder().community(society(society)).status("PENDING").build();
    }

    private static Community society(long id) {
        Community society = new Community();
        society.setId(id);
        return society;
    }

    private static AppUser user(long id, long society, String role) {
        AppUser user = new AppUser();
        user.setId(id);
        user.setRole(role);
        user.setCommunity(society(society));
        return user;
    }

    private static void signIn(Long userId, Long society, String role) {
        UserPrincipal principal = mock(UserPrincipal.class);
        when(principal.getId()).thenReturn(userId);
        when(principal.getCommunityId()).thenReturn(society);
        doReturn(List.of(new SimpleGrantedAuthority(role))).when(principal).getAuthorities();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));
    }
}
