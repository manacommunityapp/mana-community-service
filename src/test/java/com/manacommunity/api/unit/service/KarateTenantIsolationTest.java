package com.manacommunity.api.unit.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.sports.dto.KarateExamRequest;
import com.manacommunity.api.sports.dto.KarateExamResultRequest;
import com.manacommunity.api.sports.dto.KarateEnrollRequest;
import com.manacommunity.api.sports.model.KarateBatch;
import com.manacommunity.api.sports.model.KarateExam;
import com.manacommunity.api.sports.model.KarateProgram;
import com.manacommunity.api.sports.repository.KarateBatchRepository;
import com.manacommunity.api.sports.repository.KarateBeltRepository;
import com.manacommunity.api.sports.repository.KarateEnrollmentRepository;
import com.manacommunity.api.sports.repository.KarateExamRepository;
import com.manacommunity.api.sports.repository.KarateExamResultRepository;
import com.manacommunity.api.sports.repository.KarateProgramRepository;
import com.manacommunity.api.sports.service.impl.KarateServiceImpl;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class KarateTenantIsolationTest {

    private final KarateBeltRepository belts = mock(KarateBeltRepository.class);
    private final KarateProgramRepository programs = mock(KarateProgramRepository.class);
    private final KarateBatchRepository batches = mock(KarateBatchRepository.class);
    private final KarateEnrollmentRepository enrollments = mock(KarateEnrollmentRepository.class);
    private final KarateExamRepository exams = mock(KarateExamRepository.class);
    private final KarateExamResultRepository results = mock(KarateExamResultRepository.class);
    private final KarateServiceImpl service = new KarateServiceImpl(belts, programs, batches, enrollments, exams, results);

    private final Community home = Community.builder().id(10L).build();
    private final Community other = Community.builder().id(20L).build();
    private final AppUser actor = AppUser.builder().id(1L).community(home).build();

    @Test
    void programAndBatchReadsAndMutationsRejectOtherCommunity() {
        KarateProgram program = KarateProgram.builder().id(5L).community(other).build();
        KarateBatch batch = KarateBatch.builder().id(9L).program(program).build();
        when(programs.findById(5L)).thenReturn(Optional.of(program));
        when(batches.findById(9L)).thenReturn(Optional.of(batch));

        assertThatThrownBy(() -> service.listBatches(5L, actor)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.createBatch(5L, new com.manacommunity.api.sports.dto.KarateBatchRequest(), actor)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.getAttendance(9L, actor)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.updateBatchStatus(9L, "ACTIVE", actor)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.enroll(9L, new KarateEnrollRequest(), actor)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.createExam(9L, new KarateExamRequest(), actor)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.listExams(9L, actor)).isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(enrollments, exams, belts, results);
    }

    @Test
    void crossCommunityExamResultsAreRejectedBeforeRosterLookup() {
        KarateProgram program = KarateProgram.builder().id(5L).community(other).build();
        KarateBatch batch = KarateBatch.builder().id(9L).program(program).build();
        KarateExam exam = KarateExam.builder().id(12L).batch(batch).build();
        when(exams.findById(12L)).thenReturn(Optional.of(exam));

        assertThatThrownBy(() -> service.listResults(12L, actor)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.recordResult(12L, new KarateExamResultRequest(), actor)).isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(results, enrollments);
    }

    @Test
    void inCommunityExamResultsRequireEnrollmentInItsBatch() {
        KarateProgram program = KarateProgram.builder().id(5L).community(home).build();
        KarateBatch batch = KarateBatch.builder().id(9L).program(program).build();
        KarateExam exam = KarateExam.builder().id(12L).batch(batch).build();
        when(exams.findById(12L)).thenReturn(Optional.of(exam));
        when(enrollments.findByBatchIdAndUserId(9L, 42L)).thenReturn(Optional.empty());
        KarateExamResultRequest request = new KarateExamResultRequest();
        request.setUserId(42L);
        request.setResult("PASS");

        assertThatThrownBy(() -> service.recordResult(12L, request, actor)).isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(results);
    }

    @Test
    void inCommunityBatchListStillWorksAndMissingCommunityIsRejected() {
        KarateProgram program = KarateProgram.builder().id(5L).community(home).build();
        KarateBatch batch = KarateBatch.builder().id(9L).program(program).build();
        when(programs.findById(5L)).thenReturn(Optional.of(program));
        when(batches.findByProgramIdOrderByStartDateAsc(5L)).thenReturn(List.of(batch));

        assertThat(service.listBatches(5L, actor)).containsExactly(batch);
        assertThatThrownBy(() -> service.listPrograms(AppUser.builder().id(2L).build()))
                .isInstanceOf(AccessDeniedException.class);
    }
}
