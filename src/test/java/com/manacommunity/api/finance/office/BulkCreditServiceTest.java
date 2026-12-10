package com.manacommunity.api.finance.office;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.finance.dto.FinanceCreditNoteDto;
import com.manacommunity.api.finance.service.CanonicalBillingHelper;
import com.manacommunity.api.finance.service.FinanceCreditNoteService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class BulkCreditServiceTest {

    private final CanonicalBillingHelper billing = mock(CanonicalBillingHelper.class);
    private final FinanceCreditNoteService creditNotes = mock(FinanceCreditNoteService.class);
    private final BulkCreditService service = new BulkCreditService(billing, mock(AppUserRepository.class), creditNotes);
    private AppUser treasurer;

    private static CanonicalBillingHelper.BillableUnit unit(long id, String label, String flatNo) {
        AppUser resident = new AppUser();
        resident.setId(id);
        resident.setFullName("Resident " + id);
        resident.setFlatNo(flatNo);
        return new CanonicalBillingHelper.BillableUnit(resident, label, BigDecimal.ONE);
    }

    @BeforeEach
    void setUp() {
        Community community = new Community();
        community.setId(7L);
        treasurer = new AppUser();
        treasurer.setRole("TREASURER");
        treasurer.setCommunity(community);
        when(billing.resolveBillableUnits(eq(7L), anyList()))
                .thenReturn(List.of(unit(1, "A-101", "101"), unit(2, "B-101", "101"), unit(3, "A-202", "202")));
    }

    @Test
    @DisplayName("each row is checked and the problems are named")
    void previewNamesProblems() {
        BulkCreditService.Preview preview = service.preview(treasurer, """
                flat,amount,reason
                A-101,500,"Lift outage, March"
                101,100,Which block?
                a 202,250.50,Water cut
                C-9,10,Nobody there
                A-202,-5,Negative
                A-202,5,
                """);

        assertThat(preview.valid()).isEqualTo(2);
        assertThat(preview.invalid()).isEqualTo(4);
        assertThat(preview.total()).isEqualByComparingTo("750.50");
        assertThat(preview.rows().get(0).reason()).isEqualTo("Lift outage, March");
        assertThat(preview.rows().get(1).error()).contains("More than one flat");
    }

    @Test
    @DisplayName("one bad row stops the whole upload")
    void allOrNothing() {
        assertThatThrownBy(() -> service.upload(treasurer, "A-101,500,Ok\nC-9,10,Bad"))
                .isInstanceOf(InvalidInputException.class);
        verify(creditNotes, never()).create(any(), any());
    }

    @Test
    @DisplayName("a good file raises one open note per row, and cannot be uploaded twice")
    void raisesOpenNotesOnce() {
        String csv = "A-101,500,Ok\nA-202,20,Also ok";

        service.upload(treasurer, csv);

        ArgumentCaptor<FinanceCreditNoteDto> raised = ArgumentCaptor.forClass(FinanceCreditNoteDto.class);
        verify(creditNotes, times(2)).create(raised.capture(), eq(7L));
        assertThat(raised.getAllValues()).allSatisfy(n -> assertThat(n.getStatus()).isEqualTo("Open"));

        when(creditNotes.getAll(null, 7L)).thenReturn(List.of(raised.getAllValues().get(0)));
        assertThatThrownBy(() -> service.upload(treasurer, csv)).hasMessageContaining("already been uploaded");
    }
}
