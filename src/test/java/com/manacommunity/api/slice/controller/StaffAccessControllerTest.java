package com.manacommunity.api.slice.controller;

import com.manacommunity.api.dailyhelp.entity.SocietyStaffAffiliation;
import com.manacommunity.api.dailyhelp.repository.SocietyStaffAffiliationRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.RolePermission;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.staff.controller.StaffAccessRuleController;
import com.manacommunity.api.staff.controller.StaffLeaveController;
import com.manacommunity.api.staff.entity.StaffAccessRule;
import com.manacommunity.api.staff.entity.StaffLeave;
import com.manacommunity.api.staff.repository.StaffAccessRuleRepository;
import com.manacommunity.api.staff.repository.StaffLeaveRepository;
import com.manacommunity.api.staff.service.StaffAccess;
import com.manacommunity.api.staff.service.StaffAccessRuleService;
import com.manacommunity.api.staff.service.StaffLeaveService;
import com.manacommunity.api.support.BaseWebMvcTest;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({StaffAccessRuleController.class, StaffLeaveController.class})
@AutoConfigureMockMvc(addFilters = false)
@Import({StaffAccessRuleService.class, StaffLeaveService.class, StaffAccess.class, PermissionCheckService.class})
@DisplayName("Staff access rules and leave - who may do what")
class StaffAccessControllerTest extends BaseWebMvcTest {

    private static final String RULES = "/api/staff/access-rules", LEAVE = "/api/staff/leave";
    private static final long OWN = 1, OTHER = 2, COOK = 901, OUTSIDER = 902;

    @Autowired StaffAccessRuleService ruleService;
    @MockitoBean StaffAccessRuleRepository ruleRepo;
    @MockitoBean StaffLeaveRepository leaveRepo;
    @MockitoBean SocietyStaffAffiliationRepository affiliations;
    @MockitoBean LoggedInUserService loggedInUserService;

    private final Map<Long, StaffAccessRule> rules = new TreeMap<>();
    private final Map<Long, StaffLeave> leaves = new TreeMap<>();

    private final AppUser resident = user(11, "MEMBER", OWN);
    private final AppUser neighbour = user(12, "MEMBER", OWN);
    private final AppUser manager = user(13, "FACILITY_MANAGER", OWN);
    private final AppUser guardManager = user(14, "SECURITY_HEAD", OWN);
    private final AppUser guard = user(15, "GUARD", OWN);
    private final AppUser outsideAdmin = user(16, "ADMIN", OTHER);
    private final AppUser platformAdmin = user(17, "SUPER_ADMIN", null);

    @BeforeEach
    void fakeDatabase() {
        when(loggedInUserService.resolve(any())).thenAnswer(i -> ((UserPrincipal) i.getArgument(0)).getUser());
        when(affiliations.findById(COOK)).thenReturn(Optional.of(affiliation(COOK, OWN)));
        when(affiliations.findById(OUTSIDER)).thenReturn(Optional.of(affiliation(OUTSIDER, OTHER)));
        when(rolePermissionRepository.findByRoleIgnoreCase("SECURITY_HEAD"))
                .thenReturn(List.of(RolePermission.builder().permissionKey("Manage Guards").build()));
        when(communityModuleRepository.isModuleEnabled(anyLong(), anyString())).thenReturn(true);

        when(ruleRepo.save(any())).thenAnswer(i -> {
            StaffAccessRule rule = i.getArgument(0);
            if (rule.getId() == null) rule.setId(100L + rules.size());
            rules.put(rule.getId(), rule);
            return rule;
        });
        when(ruleRepo.findById(anyLong())).thenAnswer(i -> Optional.ofNullable(rules.get(i.<Long>getArgument(0))));
        when(ruleRepo.findByStaffIdAndDayOfWeek(anyLong(), anyString())).thenAnswer(i -> rules.values().stream()
                .filter(r -> r.getStaffId().equals(i.getArgument(0)) && r.getDayOfWeek().equals(i.getArgument(1)))
                .findFirst());
        when(ruleRepo.findByStaffIdAndIsActiveTrueOrderByDayOfWeek(anyLong())).thenAnswer(i -> rules.values().stream()
                .filter(r -> r.getStaffId().equals(i.getArgument(0)) && r.getIsActive()).toList());

        when(leaveRepo.save(any())).thenAnswer(i -> {
            StaffLeave leave = i.getArgument(0);
            if (leave.getId() == null) leave.setId(200L + leaves.size());
            leaves.put(leave.getId(), leave);
            return leave;
        });
        when(leaveRepo.findById(anyLong())).thenAnswer(i -> Optional.ofNullable(leaves.get(i.<Long>getArgument(0))));
        when(leaveRepo.findByStaffIdAndLeaveDate(anyLong(), any())).thenAnswer(i -> leaves.values().stream()
                .filter(l -> l.getStaffId().equals(i.getArgument(0)) && l.getLeaveDate().equals(i.getArgument(1)))
                .findFirst());
        when(leaveRepo.findByStaffIdAndCommunityIdAndLeaveDateBetweenOrderByLeaveDate(
                anyLong(), anyLong(), any(), any())).thenAnswer(i -> leaves.values().stream()
                .filter(l -> l.getStaffId().equals(i.getArgument(0)) && l.getCommunityId().equals(i.getArgument(1))
                        && !l.getLeaveDate().isBefore(i.getArgument(2)) && !l.getLeaveDate().isAfter(i.getArgument(3)))
                .toList());
    }

    @AfterEach
    void signOut() {
        TestSecurityContextHolder.clearContext();
    }

    @Test
    void onlyManagersOfTheSocietySetAccessRules() throws Exception {
        String rule = rule(COOK, "MONDAY", "08:00", "18:00");
        call(POST, RULES, resident, rule, 403);
        call(POST, RULES, guard, rule, 403);
        call(POST, RULES, outsideAdmin, rule, 404);
        call(POST, RULES, manager, rule(OUTSIDER, "MONDAY", "08:00", "18:00"), 404);
        call(POST, RULES, manager, rule(999, "MONDAY", "08:00", "18:00"), 404);
        assertThat(rules).isEmpty();

        call(POST, RULES, guardManager, rule, 201).andExpect(jsonPath("$.communityId").value(OWN));
        call(POST, RULES, manager, rule(COOK, "MONDAY", "09:00", "17:00"), 201);
        call(POST, RULES, platformAdmin, rule(COOK, "TUESDAY", "09:00", "17:00"), 201)
                .andExpect(jsonPath("$.communityId").value(OWN));
        call(GET, RULES + "/" + COOK, resident, null, 200).andExpect(jsonPath("$.length()").value(2));
        call(GET, RULES + "/" + COOK, outsideAdmin, null, 404);

        assertThat(ruleService.isAccessAllowed(COOK, "MONDAY", LocalTime.of(8, 30))).isFalse();
        assertThat(ruleService.isAccessAllowed(COOK, "MONDAY", LocalTime.of(9, 30))).isTrue();
    }

    @Test
    void onlyManagersOfTheSocietyDeleteAccessRules() throws Exception {
        call(POST, RULES, manager, rule(COOK, "MONDAY", "08:00", "18:00"), 201);
        Long id = rules.keySet().iterator().next();
        call(DELETE, RULES + "/" + id, resident, null, 403);
        call(DELETE, RULES + "/" + id, outsideAdmin, null, 404);
        assertThat(rules.get(id).getIsActive()).isTrue();
        call(DELETE, RULES + "/" + id, manager, null, 204);
        assertThat(rules.get(id).getIsActive()).isFalse();
        call(DELETE, RULES + "/9999", manager, null, 404);
    }

    @Test
    void aSocietySeesAndTakesBackARuleAnotherOneSetForItsStaff() throws Exception {
        rules.put(1L, StaffAccessRule.builder().id(1L).communityId(OTHER).staffId(COOK).dayOfWeek("MONDAY")
                .allowedFrom(LocalTime.of(3, 0)).allowedUntil(LocalTime.of(3, 1)).build());
        call(GET, RULES + "/" + COOK, manager, null, 200).andExpect(jsonPath("$[0].id").value(1));
        call(DELETE, RULES + "/1", outsideAdmin, null, 404);
        call(POST, RULES, manager, rule(COOK, "MONDAY", "08:00", "18:00"), 201)
                .andExpect(jsonPath("$.id").value(1)).andExpect(jsonPath("$.communityId").value(OWN));
    }

    @Test
    void incompleteOrImpossibleRequestsAreRejected() throws Exception {
        call(POST, RULES, manager, rule(COOK, "MONDAY", "18:00", "08:00"), 400);
        call(POST, RULES, manager, rule(COOK, "SOMEDAY", "08:00", "18:00"), 400);
        call(POST, RULES, manager, "{\"staffId\":901,\"allowedFrom\":\"08:00\",\"allowedUntil\":\"18:00\"}", 400);
        call(POST, LEAVE, resident, "{\"staffId\":901}", 400);
        call(GET, LEAVE + "/" + COOK + "?month=december", resident, null, 400);
        assertThat(rules).isEmpty();
        assertThat(leaves).isEmpty();
    }

    @Test
    void leaveStaysInsideTheSociety() throws Exception {
        call(POST, LEAVE, outsideAdmin, leave(COOK), 404);
        call(POST, LEAVE, resident, leave(OUTSIDER), 404);
        call(POST, LEAVE, resident, leave(COOK), 201).andExpect(jsonPath("$.communityId").value(OWN));
        leaves.put(1L, StaffLeave.builder().id(1L).communityId(OTHER).staffId(COOK).residentUserId(16L)
                .leaveDate(LocalDate.of(2026, 12, 2)).build());
        call(GET, LEAVE + "/" + COOK + "?month=2026-12", neighbour, null, 200)
                .andExpect(jsonPath("$.length()").value(1));
        call(GET, LEAVE + "/" + COOK + "?month=2026-11", neighbour, null, 200)
                .andExpect(jsonPath("$.length()").value(0));
        call(GET, LEAVE + "/" + COOK + "?month=2026-12", outsideAdmin, null, 404);
        call(DELETE, LEAVE + "/1", manager, null, 404);
    }

    @Test
    void leaveIsCancelledByItsAuthorOrAManagerAndCanThenBeMarkedAgain() throws Exception {
        call(POST, LEAVE, resident, leave(COOK), 201);
        Long id = leaves.keySet().iterator().next();
        call(POST, LEAVE, neighbour, leave(COOK), 409);
        call(DELETE, LEAVE + "/" + id, neighbour, null, 403);
        call(DELETE, LEAVE + "/" + id, guard, null, 403);
        call(DELETE, LEAVE + "/" + id, outsideAdmin, null, 404);
        call(DELETE, LEAVE + "/" + id, manager, null, 204);

        call(POST, LEAVE, neighbour, leave(COOK), 201)
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.residentUserId").value(neighbour.getId()));
        call(DELETE, LEAVE + "/" + id, neighbour, null, 204);
        assertThat(leaves.get(id).getStatus()).isEqualTo("CANCELLED");
    }

    private ResultActions call(HttpMethod method, String path, AppUser caller, String body, int expected) throws Exception {
        var authorities = List.of(new SimpleGrantedAuthority("ROLE_" + caller.getRole()));
        var principal = new UserPrincipal(caller.getId(), "u@example.test", null, authorities, caller);
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, authorities));
        MockHttpServletRequestBuilder call = request(method, path);
        if (body != null) call.contentType("application/json").content(body);
        return mockMvc.perform(call).andExpect(status().is(expected));
    }

    private static String rule(long staffId, String day, String from, String until) {
        return "{\"staffId\":%d,\"dayOfWeek\":\"%s\",\"allowedFrom\":\"%s\",\"allowedUntil\":\"%s\"}"
                .formatted(staffId, day, from, until);
    }

    private static String leave(long staffId) {
        return "{\"staffId\":%d,\"leaveDate\":\"2026-12-01\",\"reason\":\"Fever\"}".formatted(staffId);
    }

    private static SocietyStaffAffiliation affiliation(long id, long community) {
        return SocietyStaffAffiliation.builder().id(id).community(Community.builder().id(community).build()).build();
    }

    private static AppUser user(long id, String role, Long community) {
        return AppUser.builder().id(id).role(role)
                .community(community == null ? null : Community.builder().id(community).build()).build();
    }
}
