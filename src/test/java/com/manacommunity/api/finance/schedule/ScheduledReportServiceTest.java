package com.manacommunity.api.finance.schedule;

import com.manacommunity.api.email.EmailMessage;
import com.manacommunity.api.email.EmailService;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.finance.budget.BudgetVarianceService;
import com.manacommunity.api.finance.office.AgingReportService;
import com.manacommunity.api.finance.reconciliation.UnreconciledReportService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ScheduledReportServiceTest {

    /** A Thursday. */
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 10);

    private final FinanceReportScheduleRepository schedules = mock(FinanceReportScheduleRepository.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final BudgetVarianceService budget = mock(BudgetVarianceService.class);
    private final EmailService email = mock(EmailService.class);
    private final ScheduledReportService service = new ScheduledReportService(schedules, users,
            mock(AgingReportService.class), mock(UnreconciledReportService.class), budget);

    private final AppUser treasurer = user(1L, "TREASURER", 7L);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "email", email);
        when(users.findById(1L)).thenReturn(Optional.of(treasurer));
        when(schedules.save(any(FinanceReportSchedule.class))).thenAnswer(i -> i.getArgument(0));
        when(budget.report(any(), any())).thenReturn(new BudgetVarianceService.Report("2026-27",
                LocalDate.of(2026, 4, 1), LocalDate.of(2027, 3, 31), new BigDecimal("1000"), new BigDecimal("250"),
                new BigDecimal("750"), List.of(new BudgetVarianceService.Line("Security", new BigDecimal("1000"),
                new BigDecimal("250"), new BigDecimal("750"), 25))));
    }

    @Test
    void weeklyReportsGoOnMondayAndMonthlyOnesOnTheFirst() {
        assertThat(service.add(treasurer, new ScheduledReportService.Input("BUDGET", "WEEKLY", 1L), TODAY).getNextSendOn())
                .isEqualTo(LocalDate.of(2026, 12, 14));
        assertThat(service.add(treasurer, new ScheduledReportService.Input("BUDGET", "MONTHLY", 1L), TODAY).getNextSendOn())
                .isEqualTo(LocalDate.of(2027, 1, 1));
    }

    @Test
    void reportsCannotBeSentOutsideTheOwnFinanceOffice() {
        AppUser resident = user(2L, "RESIDENT", 7L);
        AppUser otherSociety = user(3L, "TREASURER", 8L);
        when(users.findById(2L)).thenReturn(Optional.of(resident));
        when(users.findById(3L)).thenReturn(Optional.of(otherSociety));

        for (long id : new long[]{2L, 3L}) {
            assertThatThrownBy(() -> service.add(treasurer, new ScheduledReportService.Input("BUDGET", "WEEKLY", id), TODAY))
                    .isInstanceOf(InvalidInputException.class);
        }
    }

    @Test
    void aDueReportIsEmailedAsASpreadsheetAndMovedOn() {
        FinanceReportSchedule due = schedule();
        when(schedules.findByNextSendOnLessThanEqual(TODAY)).thenReturn(List.of(due));

        assertThat(service.sendDue(TODAY)).isEqualTo(1);

        ArgumentCaptor<EmailMessage> sent = ArgumentCaptor.forClass(EmailMessage.class);
        verify(email).send(sent.capture());
        assertThat(sent.getValue().to()).isEqualTo("user1@example.test");
        assertThat(new String(sent.getValue().attachments().get(0).content(), StandardCharsets.UTF_8))
                .contains("Category,Budget,Spent,Left,Percent used")
                .contains("Security,1000,250,750,25");
        assertThat(due.getLastSentOn()).isEqualTo(TODAY);
        assertThat(due.getNextSendOn()).isEqualTo(LocalDate.of(2026, 12, 14));
    }

    @Test
    void someoneWhoLeftTheOfficeStopsReceivingIt() {
        treasurer.setRole("RESIDENT");
        FinanceReportSchedule due = schedule();
        when(schedules.findByNextSendOnLessThanEqual(TODAY)).thenReturn(List.of(due));

        assertThat(service.sendDue(TODAY)).isZero();

        verify(email, never()).send(any());
        assertThat(due.getProblem()).contains("no longer in the finance office");
        assertThat(due.getNextSendOn()).isAfter(TODAY);
    }

    @Test
    void anotherSocietysScheduleCannotBeRemoved() {
        when(schedules.findById(5L)).thenReturn(Optional.of(schedule()));

        assertThatThrownBy(() -> service.remove(user(9L, "ADMIN", 8L), 5L)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void textThatLooksLikeAFormulaIsNeutralised() {
        String csv = new String(ScheduledReportService.csv(List.of(
                Arrays.<Object>asList("=HYPERLINK(\"x\")", new BigDecimal("-50"), "a,b", null))), StandardCharsets.UTF_8);

        assertThat(csv).contains("\"'=HYPERLINK(\"\"x\"\")\",-50,\"a,b\",");
    }

    private static FinanceReportSchedule schedule() {
        return FinanceReportSchedule.builder().id(5L).communityId(7L).report("BUDGET").frequency("WEEKLY")
                .recipientId(1L).nextSendOn(TODAY).build();
    }

    private static AppUser user(long id, String role, long communityId) {
        AppUser user = new AppUser();
        user.setId(id);
        user.setRole(role);
        user.setFullName("User " + id);
        user.setEmail("user" + id + "@example.test");
        Community community = new Community();
        community.setId(communityId);
        user.setCommunity(community);
        return user;
    }
}
