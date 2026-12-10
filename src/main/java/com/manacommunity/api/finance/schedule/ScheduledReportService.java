package com.manacommunity.api.finance.schedule;

import com.manacommunity.api.email.EmailMessage;
import com.manacommunity.api.email.EmailService;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.finance.budget.BudgetVarianceService;
import com.manacommunity.api.finance.office.AgingReportService;
import com.manacommunity.api.finance.office.FinanceOffice;
import com.manacommunity.api.finance.reconciliation.UnreconciledReportService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Emails finance reports as spreadsheets (CSV): weekly ones on Monday, monthly ones on the 1st.
 *
 * <p>Reports only go to members of the society's own finance office, and each is built as that person, so
 * someone who leaves the office stops receiving them.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ScheduledReportService {

    public enum Report {
        DEFAULTERS("Overdue maintenance"),
        UNRECONCILED("Items to reconcile"),
        BUDGET("Budget and spending");

        final String title;

        Report(String title) {
            this.title = title;
        }
    }

    public enum Frequency { WEEKLY, MONTHLY }

    private final FinanceReportScheduleRepository schedules;
    private final AppUserRepository users;
    private final AgingReportService aging;
    private final UnreconciledReportService unreconciled;
    private final BudgetVarianceService budget;

    @Autowired(required = false)
    private EmailService email;

    public record Option(String key, String name) {
    }

    public record Person(Long id, String name, String email) {
    }

    public record Row(Long id, String reportName, String frequency, String recipient, String email,
                      LocalDate nextSendOn, LocalDate lastSentOn, String problem) {
    }

    public record View(List<Row> schedules, List<Option> reports, List<Person> people) {
    }

    public record Input(String report, String frequency, Long recipientId) {
    }

    /** A report ready to attach. */
    record Sheet(String summary, List<List<Object>> rows) {
    }

    public View view(AppUser office) {
        Long communityId = FinanceOffice.require(office);
        List<Person> people = users.findByCommunityId(communityId).stream()
                .filter(u -> mayReceive(u, communityId))
                .map(u -> new Person(u.getId(), u.getFullName(), u.getEmail()))
                .sorted(Comparator.comparing(Person::email))
                .toList();
        List<Row> rows = schedules.findByCommunityIdOrderByIdAsc(communityId).stream().map(s -> {
            AppUser to = users.findById(s.getRecipientId()).orElse(null);
            return new Row(s.getId(), Report.valueOf(s.getReport()).title, s.getFrequency(),
                    to == null ? "Removed user" : to.getFullName(), to == null ? null : to.getEmail(),
                    s.getNextSendOn(), s.getLastSentOn(), s.getProblem());
        }).toList();
        List<Option> reports = Arrays.stream(Report.values()).map(r -> new Option(r.name(), r.title)).toList();
        return new View(rows, reports, people);
    }

    public FinanceReportSchedule add(AppUser office, Input in, LocalDate today) {
        Long communityId = FinanceOffice.require(office);
        Report report = parse(Report.class, in.report(), "Choose a report.");
        Frequency frequency = parse(Frequency.class, in.frequency(), "Choose weekly or monthly.");
        AppUser to = in.recipientId() == null ? null : users.findById(in.recipientId()).orElse(null);
        if (to == null || !mayReceive(to, communityId)) {
            throw new InvalidInputException("Reports go only to members of your finance office who have an email address.");
        }
        if (schedules.existsByCommunityIdAndReportAndRecipientId(communityId, report.name(), to.getId())) {
            throw new InvalidInputException(to.getFullName() + " already receives this report.");
        }
        return schedules.save(FinanceReportSchedule.builder()
                .communityId(communityId).report(report.name()).frequency(frequency.name()).recipientId(to.getId())
                .nextSendOn(nextAfter(frequency, today)).createdBy(office.getFullName()).createdAt(LocalDateTime.now())
                .build());
    }

    public void remove(AppUser office, Long id) {
        schedules.delete(mine(office, id));
    }

    /** Sends one straight away, without moving its next date. */
    public void sendNow(AppUser office, Long id, LocalDate today) {
        FinanceReportSchedule schedule = mine(office, id);
        send(schedule, today);
        schedule.setLastSentOn(today);
        schedule.setProblem(null);
        schedules.save(schedule);
    }

    @Scheduled(cron = "0 0 7 * * *")
    public void sendDueReports() {
        sendDue(LocalDate.now());
    }

    /** A report that cannot be sent notes why and waits for its next date; the others still go. */
    int sendDue(LocalDate today) {
        int sent = 0;
        for (FinanceReportSchedule schedule : schedules.findByNextSendOnLessThanEqual(today)) {
            try {
                send(schedule, today);
                schedule.setLastSentOn(today);
                schedule.setProblem(null);
                sent++;
            } catch (RuntimeException e) {
                log.warn("Scheduled report {} was not sent: {}", schedule.getId(), e.getMessage());
                String why = e.getMessage() == null ? "Could not build the report." : e.getMessage();
                schedule.setProblem(why.length() > 300 ? why.substring(0, 300) : why);
            }
            schedule.setNextSendOn(nextAfter(Frequency.valueOf(schedule.getFrequency()), today));
            schedules.save(schedule);
        }
        return sent;
    }

    static LocalDate nextAfter(Frequency frequency, LocalDate day) {
        return frequency == Frequency.WEEKLY
                ? day.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                : day.with(TemporalAdjusters.firstDayOfNextMonth());
    }

    private void send(FinanceReportSchedule schedule, LocalDate today) {
        if (email == null) {
            throw new InvalidInputException("Email is not set up on this server.");
        }
        AppUser to = users.findById(schedule.getRecipientId()).orElse(null);
        if (to == null || !mayReceive(to, schedule.getCommunityId())) {
            throw new InvalidInputException("The person is no longer in the finance office.");
        }
        Report report = Report.valueOf(schedule.getReport());
        Sheet sheet = build(report, to, today);
        String file = report.name().toLowerCase() + "-" + today + ".csv";
        email.send(EmailMessage.builder()
                .to(to.getEmail())
                .toName(to.getFullName())
                .subject(report.title + " on " + today)
                .htmlBody("<p>" + sheet.summary() + "</p><p>The details are attached.</p>"
                        + "<p>You can stop this email in the Finance office, under Email reports.</p>")
                .attachments(List.of(new EmailMessage.Attachment(file, "text/csv", csv(sheet.rows()))))
                .build());
    }

    private Sheet build(Report report, AppUser as, LocalDate today) {
        return switch (report) {
            case DEFAULTERS -> {
                AgingReportService.Aging a = aging.aging(as, today, true);
                yield sheet(a.rows().size() + " flats are overdue.",
                        List.of("Flat", "Resident", "1-30 days", "31-60 days", "61-90 days", "Over 90 days", "Total owed"),
                        a.rows().stream().map(r -> Arrays.<Object>asList(r.flat(), r.resident(), r.days1to30(),
                                r.days31to60(), r.days61to90(), r.over90(), r.total())));
            }
            case UNRECONCILED -> {
                UnreconciledReportService.Report u = unreconciled.report(as, today);
                yield sheet(u.count() + " items are waiting to be reconciled.",
                        List.of("Kind", "Date", "What", "Reference", "Amount", "Days old"),
                        u.groups().stream().flatMap(g -> g.items().stream().map(i -> Arrays.<Object>asList(
                                g.title(), i.date(), i.description(), i.reference(), i.amount(), i.daysOld()))));
            }
            case BUDGET -> {
                BudgetVarianceService.Report b = budget.report(as, null);
                yield sheet("In " + b.financialYear() + " so far Rs " + b.spent().toPlainString()
                                + " has been spent of a budget of Rs " + b.budget().toPlainString() + ".",
                        List.of("Category", "Budget", "Spent", "Left", "Percent used"),
                        b.lines().stream().map(l -> Arrays.<Object>asList(l.category(), l.budget(), l.spent(),
                                l.left(), l.percentUsed())));
            }
        };
    }

    private static Sheet sheet(String summary, List<String> headings, Stream<List<Object>> body) {
        List<List<Object>> rows = new ArrayList<>();
        rows.add(new ArrayList<>(headings));
        body.forEach(rows::add);
        return new Sheet(summary, rows);
    }

    static byte[] csv(List<List<Object>> rows) {
        String text = rows.stream()
                .map(row -> row.stream().map(ScheduledReportService::cell).collect(Collectors.joining(",")))
                .collect(Collectors.joining("\r\n"));
        // The mark at the start makes Excel read the file as UTF-8.
        return ("﻿" + text + "\r\n").getBytes(StandardCharsets.UTF_8);
    }

    private static String cell(Object value) {
        if (value == null) return "";
        if (value instanceof BigDecimal number) return number.toPlainString();
        if (value instanceof Number || value instanceof LocalDate) return value.toString();
        String text = value.toString();
        // Text from a bank statement or a name must not be run as a spreadsheet formula.
        if (!text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0) {
            text = "'" + text;
        }
        return text.contains(",") || text.contains("\"") || text.contains("\n")
                ? "\"" + text.replace("\"", "\"\"") + "\"" : text;
    }

    private FinanceReportSchedule mine(AppUser office, Long id) {
        Long communityId = FinanceOffice.require(office);
        return schedules.findById(id)
                .filter(s -> s.getCommunityId().equals(communityId))
                .orElseThrow(() -> new ResourceNotFoundException("Scheduled report", id));
    }

    private static boolean mayReceive(AppUser user, Long communityId) {
        return user.getCommunity() != null && communityId.equals(user.getCommunity().getId())
                && !Boolean.FALSE.equals(user.getIsActive())
                && user.getEmail() != null && !user.getEmail().isBlank()
                && FinanceOffice.is(user);
    }

    private static <E extends Enum<E>> E parse(Class<E> type, String value, String otherwise) {
        try {
            return Enum.valueOf(type, value == null ? "" : value.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new InvalidInputException(otherwise);
        }
    }
}
