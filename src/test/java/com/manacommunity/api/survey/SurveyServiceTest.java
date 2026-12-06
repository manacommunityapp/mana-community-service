package com.manacommunity.api.survey;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.gate.ops.GateTestUsers;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SurveyServiceTest {

    private final SurveyRepository surveys = mock(SurveyRepository.class);
    private final SurveyQuestionRepository questions = mock(SurveyQuestionRepository.class);
    private final SurveyAnswerRepository answers = mock(SurveyAnswerRepository.class);
    private final SurveyParticipationRepository participations = mock(SurveyParticipationRepository.class);
    private final SurveyService service = new SurveyService(surveys, questions, answers, participations);
    private final LocalDate today = LocalDate.of(2026, 12, 7);
    private final AppUser office = GateTestUsers.user(2, "ESTATE_MANAGER", 5);
    private final List<Survey> storedSurveys = new ArrayList<>();
    private final List<SurveyQuestion> storedQuestions = new ArrayList<>();
    private final List<SurveyAnswer> storedAnswers = new ArrayList<>();
    private final List<SurveyParticipation> storedParticipations = new ArrayList<>();

    SurveyServiceTest() {
        when(surveys.save(any())).thenAnswer(call -> {
            Survey s = call.getArgument(0);
            if (s.getId() == null) {
                s.setId((long) storedSurveys.size() + 1);
                storedSurveys.add(s);
            }
            return s;
        });
        when(surveys.findById(any())).thenAnswer(call -> storedSurveys.stream().filter(s -> s.getId().equals(call.getArgument(0))).findFirst());
        when(surveys.findByCommunityIdOrderByCreatedAtDesc(5L)).thenAnswer(call -> new ArrayList<>(storedSurveys));
        when(questions.saveAll(any())).thenAnswer(call -> {
            List<SurveyQuestion> list = new ArrayList<>(call.<Iterable<SurveyQuestion>>getArgument(0).iterator().hasNext()
                    ? (List<SurveyQuestion>) call.getArgument(0) : List.of());
            list.forEach(q -> {
                q.setId((long) storedQuestions.size() + 1);
                storedQuestions.add(q);
            });
            return list;
        });
        when(questions.findBySurveyIdOrderByPositionAsc(any())).thenAnswer(call ->
                storedQuestions.stream().filter(q -> q.getSurveyId().equals(call.getArgument(0))).toList());
        when(answers.saveAll(any())).thenAnswer(call -> {
            List<SurveyAnswer> list = (List<SurveyAnswer>) call.getArgument(0);
            storedAnswers.addAll(list);
            return list;
        });
        when(answers.findBySurveyId(any())).thenAnswer(call -> new ArrayList<>(storedAnswers));
        when(participations.save(any())).thenAnswer(call -> {
            SurveyParticipation p = call.getArgument(0);
            storedParticipations.add(p);
            return p;
        });
        when(participations.existsBySurveyIdAndUserId(any(), any())).thenAnswer(call ->
                storedParticipations.stream().anyMatch(p -> p.getSurveyId().equals(call.getArgument(0)) && p.getUserId().equals(call.getArgument(1))));
        when(participations.countBySurveyId(any())).thenAnswer(call -> (long) storedParticipations.size());
        when(participations.findByUserId(any())).thenAnswer(call ->
                storedParticipations.stream().filter(p -> p.getUserId().equals(call.getArgument(0))).toList());
    }

    private AppUser resident(long id, String tower) {
        AppUser user = GateTestUsers.user(id, "RESIDENT", 5);
        when(user.getTower()).thenReturn(tower);
        return user;
    }

    private SurveyService.Input lift(boolean anonymous, String tower) {
        return new SurveyService.Input("Lift upgrade", "Tell us what you think", anonymous, tower, null, List.of(
                new SurveyService.QuestionInput("Which option?", "single", List.of("Replace", "Repair", "Leave"), true),
                new SurveyService.QuestionInput("Which days suit?", "multi", List.of("Sat", "Sun", "Mon"), false),
                new SurveyService.QuestionInput("How satisfied are you now?", "rating", null, true),
                new SurveyService.QuestionInput("Anything to add?", "text", null, false)));
    }

    @Test
    @DisplayName("the office writes a survey; a resident cannot, and bad questions are refused")
    void creating() {
        SurveyService.SurveyView made = service.create(office, lift(false, null), today);
        assertThat(made.questions()).hasSize(4);
        assertThat(made.questions().get(0).options()).containsExactly("Replace", "Repair", "Leave");

        assertThatThrownBy(() -> service.create(resident(9, "A"), lift(false, null), today)).isInstanceOf(UnauthorizedActionException.class);
        assertThatThrownBy(() -> service.create(office, new SurveyService.Input("T", null, false, null, null, List.of()), today))
                .hasMessageContaining("1 to 30");
        assertThatThrownBy(() -> service.create(office, new SurveyService.Input("T", null, false, null, null,
                List.of(new SurveyService.QuestionInput("Pick", "single", List.of("Only one"), false))), today)).hasMessageContaining("2 to 20");
        assertThatThrownBy(() -> service.create(office, new SurveyService.Input("T", null, false, null, "2026-12-01",
                List.of(new SurveyService.QuestionInput("Q", "text", null, false))), today)).hasMessageContaining("past");
    }

    @Test
    @DisplayName("a resident answers once; required, option and rating rules apply")
    void answering() {
        SurveyService.SurveyView made = service.create(office, lift(false, null), today);
        Long id = made.survey().getId();
        List<Long> q = made.questions().stream().map(SurveyService.QuestionView::id).toList();
        AppUser asha = resident(10, "A");

        assertThatThrownBy(() -> service.submit(asha, id, Map.of(q.get(0), List.of("Replace")), today)).hasMessageContaining("How satisfied");
        assertThatThrownBy(() -> service.submit(asha, id, Map.of(q.get(0), List.of("Burn it down"), q.get(2), List.of("4")), today))
                .hasMessageContaining("Choose one");
        assertThatThrownBy(() -> service.submit(asha, id, Map.of(q.get(0), List.of("Replace"), q.get(2), List.of("9")), today))
                .hasMessageContaining("1 to 5");

        service.submit(asha, id, Map.of(q.get(0), List.of("Replace"), q.get(1), List.of("Sat", "Mon"), q.get(2), List.of("4"), q.get(3), List.of("Soon please")), today);
        assertThatThrownBy(() -> service.submit(asha, id, Map.of(q.get(0), List.of("Repair"), q.get(2), List.of("3")), today))
                .hasMessageContaining("already answered");
        assertThat(service.get(asha, id, today).answered()).isTrue();
    }

    @Test
    @DisplayName("the office reads totals: option counts, rating average and distribution, and the written answers")
    void results() {
        SurveyService.SurveyView made = service.create(office, lift(false, null), today);
        Long id = made.survey().getId();
        List<Long> q = made.questions().stream().map(SurveyService.QuestionView::id).toList();
        service.submit(resident(10, "A"), id, Map.of(q.get(0), List.of("Replace"), q.get(1), List.of("Sat"), q.get(2), List.of("4"), q.get(3), List.of("Soon")), today);
        service.submit(resident(11, "B"), id, Map.of(q.get(0), List.of("Replace"), q.get(1), List.of("Sat", "Sun"), q.get(2), List.of("5")), today);
        service.submit(resident(12, "A"), id, Map.of(q.get(0), List.of("Leave"), q.get(2), List.of("2")), today);

        SurveyService.Results totals = service.results(office, id);
        assertThat(totals.responses()).isEqualTo(3);
        assertThat(totals.questions().get(0).counts()).containsEntry("Replace", 2L).containsEntry("Repair", 0L).containsEntry("Leave", 1L);
        assertThat(totals.questions().get(1).counts()).containsEntry("Sat", 2L).containsEntry("Sun", 1L).containsEntry("Mon", 0L);
        assertThat(totals.questions().get(2).average()).isEqualTo(3.67);
        assertThat(totals.questions().get(2).counts()).containsEntry("4", 1L).containsEntry("1", 0L);
        assertThat(totals.questions().get(3).texts()).containsExactly("Soon");
        assertThatThrownBy(() -> service.results(resident(10, "A"), id)).isInstanceOf(UnauthorizedActionException.class);
    }

    @Test
    @DisplayName("an anonymous survey stores no respondent with the answers but still stops a second go")
    void anonymous() {
        SurveyService.SurveyView made = service.create(office, lift(true, null), today);
        Long id = made.survey().getId();
        List<Long> q = made.questions().stream().map(SurveyService.QuestionView::id).toList();
        AppUser asha = resident(10, "A");
        service.submit(asha, id, Map.of(q.get(0), List.of("Replace"), q.get(2), List.of("5")), today);
        assertThat(storedAnswers).isNotEmpty().allMatch(a -> a.getRespondentId() == null);
        assertThat(storedParticipations).hasSize(1);
        assertThatThrownBy(() -> service.submit(asha, id, Map.of(q.get(0), List.of("Replace"), q.get(2), List.of("5")), today))
                .hasMessageContaining("already answered");
    }

    @Test
    @DisplayName("a tower's survey is not offered to other towers; a closed or expired one cannot be answered")
    void audienceAndClosing() {
        SurveyService.SurveyView made = service.create(office, lift(false, "A"), today);
        Long id = made.survey().getId();
        List<Long> q = made.questions().stream().map(SurveyService.QuestionView::id).toList();
        AppUser inB = resident(20, "B");
        assertThat(service.list(inB, today)).isEmpty();
        assertThatThrownBy(() -> service.get(inB, id, today)).isInstanceOf(ResourceNotFoundException.class);
        assertThat(service.list(resident(21, "a"), today)).hasSize(1);
        assertThat(service.list(office, today)).hasSize(1);

        service.close(office, id);
        assertThatThrownBy(() -> service.submit(resident(22, "A"), id, Map.of(q.get(0), List.of("Replace"), q.get(2), List.of("3")), today))
                .hasMessageContaining("closed");

        SurveyService.SurveyView expiring = service.create(office, new SurveyService.Input("Short", null, false, null, "2026-12-08",
                List.of(new SurveyService.QuestionInput("Q", "text", null, true))), today);
        Long expiringId = expiring.survey().getId();
        Long qId = expiring.questions().get(0).id();
        assertThatThrownBy(() -> service.submit(resident(23, "A"), expiringId, Map.of(qId, List.of("hi")), today.plusDays(2)))
                .hasMessageContaining("closed");
    }

    @Test
    @DisplayName("another society's survey is not found")
    void isolation() {
        SurveyService.SurveyView made = service.create(office, lift(false, null), today);
        AppUser elsewhere = GateTestUsers.user(30, "ESTATE_MANAGER", 99);
        assertThatThrownBy(() -> service.results(elsewhere, made.survey().getId())).isInstanceOf(ResourceNotFoundException.class);
        Optional.empty();
    }
}
