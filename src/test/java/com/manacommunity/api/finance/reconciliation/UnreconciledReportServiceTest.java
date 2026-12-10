package com.manacommunity.api.finance.reconciliation;

import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.finance.entity.BrsLine;
import com.manacommunity.api.finance.entity.BrsSession;
import com.manacommunity.api.finance.entity.ChequePaymentRecord;
import com.manacommunity.api.finance.office.CashCountRepository;
import com.manacommunity.api.finance.office.OfflinePaymentClaimRepository;
import com.manacommunity.api.finance.repository.BrsLineRepository;
import com.manacommunity.api.finance.repository.BrsSessionRepository;
import com.manacommunity.api.finance.repository.ChequePaymentRecordRepository;
import com.manacommunity.api.finance.repository.PaymentGatewaySettlementRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class UnreconciledReportServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 10);

    private final BrsSessionRepository sessions = mock(BrsSessionRepository.class);
    private final BrsLineRepository lines = mock(BrsLineRepository.class);
    private final ChequePaymentRecordRepository cheques = mock(ChequePaymentRecordRepository.class);
    private final UnreconciledReportService service = new UnreconciledReportService(sessions, lines, cheques,
            mock(PaymentGatewaySettlementRepository.class), mock(OfflinePaymentClaimRepository.class),
            mock(CashCountRepository.class));

    @Test
    void listsOnlyWhatIsStillOpenOldestFirst() {
        BrsSession session = BrsSession.builder().id(1L).communityId(7L).build();
        when(sessions.findByCommunityIdOrderByCreatedAtDesc(7L)).thenReturn(List.of(session));
        when(lines.findBySessionIdOrderByValueDateAsc(1L)).thenReturn(List.of(
                bankLine("Unknown credit", "UNMATCHED", TODAY.minusDays(3), "1200", null),
                bankLine("Matched already", "MATCHED_INVOICE", TODAY.minusDays(30), "900", null),
                bankLine("Bank charge", "SUSPENSE", TODAY.minusDays(9), null, "50")));
        when(cheques.findByCommunityIdOrderByCreatedAtDesc(7L)).thenReturn(List.of(
                cheque("CLEARED"), cheque("DEPOSITED"), cheque("BOUNCED")));

        UnreconciledReportService.Report report = service.report(user("ADMIN"), TODAY);

        assertThat(report.count()).isEqualTo(3);
        assertThat(report.groups()).extracting(UnreconciledReportService.Group::key)
                .containsExactly("BANK_LINES", "CHEQUES");
        UnreconciledReportService.Group bank = report.groups().get(0);
        assertThat(bank.items()).extracting(UnreconciledReportService.Item::description)
                .containsExactly("Bank charge", "Unknown credit");
        assertThat(bank.total()).isEqualByComparingTo("1150");
    }

    @Test
    void residentsCannotSeeIt() {
        assertThatThrownBy(() -> service.report(user("RESIDENT"), TODAY))
                .isInstanceOf(UnauthorizedActionException.class);
    }

    private static BrsLine bankLine(String text, String status, LocalDate date, String credit, String debit) {
        return BrsLine.builder().description(text).matchStatus(status).valueDate(date)
                .creditAmount(credit == null ? null : new BigDecimal(credit))
                .debitAmount(debit == null ? null : new BigDecimal(debit)).build();
    }

    private static ChequePaymentRecord cheque(String status) {
        return ChequePaymentRecord.builder().status(status).amount(new BigDecimal("2000"))
                .chequeNumber("000123").chequeDate(TODAY.minusDays(5)).flatNo("A-101").build();
    }

    private static AppUser user(String role) {
        AppUser user = new AppUser();
        user.setRole(role);
        Community community = new Community();
        community.setId(7L);
        user.setCommunity(community);
        return user;
    }
}
