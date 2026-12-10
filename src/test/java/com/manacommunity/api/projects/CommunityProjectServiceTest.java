package com.manacommunity.api.projects;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.projects.entity.CommunityProject;
import com.manacommunity.api.projects.entity.CommunityProjectExpense;
import com.manacommunity.api.projects.repository.CommunityProjectExpenseRepository;
import com.manacommunity.api.projects.repository.CommunityProjectMilestoneRepository;
import com.manacommunity.api.projects.repository.CommunityProjectRepository;
import com.manacommunity.api.projects.service.CommunityProjectService;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CommunityProjectServiceTest {

    private final CommunityProjectRepository projects = mock(CommunityProjectRepository.class);
    private final CommunityProjectMilestoneRepository milestones = mock(CommunityProjectMilestoneRepository.class);
    private final CommunityProjectExpenseRepository expenses = mock(CommunityProjectExpenseRepository.class);
    private final CommunityProjectService service = new CommunityProjectService(projects, milestones, expenses);

    private static AppUser user(String role) {
        Community community = new Community();
        community.setId(7L);
        AppUser user = new AppUser();
        user.setId(1L);
        user.setFullName("Asha");
        user.setRole(role);
        user.setCommunity(community);
        return user;
    }

    private static CommunityProject project(String status) {
        return CommunityProject.builder().id(4L).communityId(7L).title("Solar").status(status).category("UTILITIES")
                .priority("HIGH").fundingSource("CORPUS").approvedBudget(new BigDecimal("1000.00"))
                .targetDate(LocalDate.now().plusMonths(3)).build();
    }

    private static CommunityProjectService.NewProject request(String resolutionId, String target) {
        return new CommunityProjectService.NewProject("Solar", null, "utilities", "high", new BigDecimal("1000"),
                "corpus", target, null, resolutionId);
    }

    @Test
    @DisplayName("only the office adds a project; one from a resolution starts approved")
    void creating() {
        when(projects.save(any())).thenAnswer(call -> {
            CommunityProject p = call.getArgument(0);
            p.setId(4L);
            return p;
        });

        assertThat(service.create(user("ADMIN"), request("manual", "2027-06-30")).status()).isEqualTo("PROPOSAL");
        assertThat(service.create(user("ADMIN"), request("res-7", "2027-06-30")).status()).isEqualTo("APPROVED");
        assertThatThrownBy(() -> service.create(user("RESIDENT"), request("manual", "2027-06-30")))
                .isInstanceOf(UnauthorizedActionException.class);
        assertThatThrownBy(() -> service.create(user("ADMIN"), request("manual", "June 2027")))
                .isInstanceOf(InvalidInputException.class);
    }

    @Test
    @DisplayName("spending is added up against the budget")
    void budget() {
        when(projects.findByIdAndCommunityId(4L, 7L)).thenReturn(Optional.of(project("IN_PROGRESS")));
        when(expenses.findByProjectIdInOrderByExpenseDateDescIdDesc(anyCollection())).thenReturn(List.of(
                CommunityProjectExpense.builder().id(1L).projectId(4L).amount(new BigDecimal("1250.00"))
                        .expenseDate(LocalDate.now()).build()));

        CommunityProjectService.Project view = service.get(user("RESIDENT"), 4L);

        assertThat(view.budget().spent()).isEqualByComparingTo("1250.00");
        assertThat(view.budget().remaining()).isEqualByComparingTo("-250.00");
        assertThat(view.budget().utilizationPercent()).isEqualTo(125);
    }

    @Test
    @DisplayName("a project of another society is not found, and a finished one cannot move on")
    void guarded() {
        when(projects.findByIdAndCommunityId(4L, 7L)).thenReturn(Optional.of(project("COMPLETED")));

        assertThatThrownBy(() -> service.advance(user("ADMIN"), 4L)).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> service.get(user("ADMIN"), 99L)).isInstanceOf(ResourceNotFoundException.class);
    }
}
