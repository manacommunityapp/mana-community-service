package com.manacommunity.api.survey;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Multi-question surveys: the office writes and closes them, residents answer once, the office reads the totals. */
@Service
@RequiredArgsConstructor
public class SurveyService {

    private static final List<String> OFFICE = List.of("SUPER_ADMIN", "ADMIN", "COMMUNITY_ADMIN", "ESTATE_MANAGER",
            "FACILITY_MANAGER", "UTILITY_MANAGER", "SECRETARY", "PRESIDENT");
    private static final int MOST_QUESTIONS = 30;
    private static final int MOST_OPTIONS = 20;
    private static final int MOST_TEXT_ANSWERS_SHOWN = 200;

    private final SurveyRepository surveys;
    private final SurveyQuestionRepository questions;
    private final SurveyAnswerRepository answers;
    private final SurveyParticipationRepository participations;

    public record QuestionInput(String prompt, String type, List<String> options, Boolean required) {
    }

    public record Input(String title, String description, Boolean anonymous, String tower, String closesOn,
                        List<QuestionInput> questions) {
    }

    public record QuestionView(Long id, int position, String prompt, SurveyQuestion.Type type, List<String> options, boolean required) {
    }

    public record SurveyView(Survey survey, List<QuestionView> questions, boolean answered, Long responses) {
    }

    public record QuestionResult(Long questionId, String prompt, SurveyQuestion.Type type, Map<String, Long> counts,
                                 Double average, List<String> texts) {
    }

    public record Results(Survey survey, long responses, List<QuestionResult> questions) {
    }

    public static boolean isOffice(AppUser user) {
        return OFFICE.stream().anyMatch(user::hasRole);
    }

    @Transactional
    public SurveyView create(AppUser office, Input input, LocalDate today) {
        Long communityId = requireOffice(office);
        if (input.title() == null || input.title().isBlank()) {
            throw new InvalidInputException("Give the survey a title.");
        }
        List<QuestionInput> asked = input.questions() == null ? List.of() : input.questions();
        if (asked.isEmpty() || asked.size() > MOST_QUESTIONS) {
            throw new InvalidInputException("A survey has 1 to " + MOST_QUESTIONS + " questions.");
        }
        LocalDate closes = input.closesOn() == null || input.closesOn().isBlank() ? null : parse(input.closesOn());
        if (closes != null && closes.isBefore(today)) {
            throw new InvalidInputException("The closing date cannot be in the past.");
        }
        List<SurveyQuestion> built = new ArrayList<>();
        for (int i = 0; i < asked.size(); i++) {
            built.add(buildQuestion(asked.get(i), i + 1));
        }
        Survey survey = surveys.save(Survey.builder().communityId(communityId).title(input.title().trim())
                .description(blank(input.description())).anonymous(Boolean.TRUE.equals(input.anonymous()))
                .tower(blank(input.tower())).closesOn(closes).status(Survey.Status.OPEN)
                .createdBy(office.getFullName()).createdAt(LocalDateTime.now()).build());
        built.forEach(q -> q.setSurveyId(survey.getId()));
        List<SurveyQuestion> saved = questions.saveAll(built);
        return view(survey, saved, false, 0L);
    }

    /** The office sees every survey of the society; a resident sees the open ones meant for them. */
    @Transactional(readOnly = true)
    public List<SurveyView> list(AppUser user, LocalDate today) {
        Long communityId = communityOf(user);
        boolean office = isOffice(user);
        Set<Long> answered = participations.findByUserId(user.getId()).stream().map(SurveyParticipation::getSurveyId).collect(Collectors.toSet());
        return surveys.findByCommunityIdOrderByCreatedAtDesc(communityId).stream()
                .filter(s -> office || (isOpen(s, today) && reaches(s, user)))
                .map(s -> view(s, questions.findBySurveyIdOrderByPositionAsc(s.getId()), answered.contains(s.getId()),
                        office ? participations.countBySurveyId(s.getId()) : null))
                .toList();
    }

    @Transactional(readOnly = true)
    public SurveyView get(AppUser user, Long id, LocalDate today) {
        Survey survey = visible(user, id);
        boolean office = isOffice(user);
        if (!office && !(isOpen(survey, today) && reaches(survey, user))) {
            throw new ResourceNotFoundException("Survey", id);
        }
        return view(survey, questions.findBySurveyIdOrderByPositionAsc(id), participations.existsBySurveyIdAndUserId(id, user.getId()),
                office ? participations.countBySurveyId(id) : null);
    }

    /** @param responses question id to the choices made, or the text or rating given */
    @Transactional
    public void submit(AppUser user, Long id, Map<Long, List<String>> responses, LocalDate today) {
        Survey survey = visible(user, id);
        if (!isOpen(survey, today)) {
            throw new InvalidInputException("This survey is closed.");
        }
        if (!reaches(survey, user)) {
            throw new ResourceNotFoundException("Survey", id);
        }
        if (participations.existsBySurveyIdAndUserId(id, user.getId())) {
            throw new InvalidInputException("You have already answered this survey.");
        }
        List<SurveyAnswer> toSave = new ArrayList<>();
        Map<Long, List<String>> given = responses == null ? Map.of() : responses;
        Long respondent = survey.isAnonymous() ? null : user.getId();
        for (SurveyQuestion q : questions.findBySurveyIdOrderByPositionAsc(id)) {
            List<String> values = given.getOrDefault(q.getId(), List.of()).stream()
                    .filter(v -> v != null && !v.isBlank()).map(String::trim).toList();
            if (values.isEmpty()) {
                if (q.isRequired()) {
                    throw new InvalidInputException("Please answer: " + q.getPrompt());
                }
                continue;
            }
            switch (q.getType()) {
                case SINGLE -> {
                    if (values.size() != 1 || !q.optionList().contains(values.get(0))) {
                        throw new InvalidInputException("Choose one of the options for: " + q.getPrompt());
                    }
                    toSave.add(answer(id, q, respondent, values.get(0), null));
                }
                case MULTI -> {
                    if (!q.optionList().containsAll(values) || values.stream().distinct().count() != values.size()) {
                        throw new InvalidInputException("Choose from the options for: " + q.getPrompt());
                    }
                    values.forEach(v -> toSave.add(answer(id, q, respondent, v, null)));
                }
                case RATING -> {
                    int rating = rating(values.get(0));
                    toSave.add(answer(id, q, respondent, null, rating));
                }
                case TEXT -> {
                    if (values.get(0).length() > 2000) {
                        throw new InvalidInputException("Keep the answer to " + q.getPrompt() + " under 2,000 characters.");
                    }
                    toSave.add(answer(id, q, respondent, values.get(0), null));
                }
            }
        }
        participations.save(SurveyParticipation.builder().surveyId(id).userId(user.getId()).answeredOn(today).build());
        answers.saveAll(toSave);
    }

    @Transactional
    public Survey close(AppUser office, Long id) {
        requireOffice(office);
        Survey survey = visible(office, id);
        survey.setStatus(Survey.Status.CLOSED);
        return surveys.save(survey);
    }

    @Transactional(readOnly = true)
    public Results results(AppUser office, Long id) {
        requireOffice(office);
        Survey survey = visible(office, id);
        List<SurveyAnswer> all = answers.findBySurveyId(id);
        List<QuestionResult> out = new ArrayList<>();
        for (SurveyQuestion q : questions.findBySurveyIdOrderByPositionAsc(id)) {
            List<SurveyAnswer> mine = all.stream().filter(a -> a.getQuestionId().equals(q.getId())).toList();
            Map<String, Long> counts = new LinkedHashMap<>();
            Double average = null;
            List<String> texts = List.of();
            switch (q.getType()) {
                case SINGLE, MULTI -> {
                    q.optionList().forEach(o -> counts.put(o, 0L));
                    mine.forEach(a -> counts.merge(a.getAnswerText(), 1L, Long::sum));
                }
                case RATING -> {
                    for (int star = 1; star <= 5; star++) {
                        counts.put(String.valueOf(star), 0L);
                    }
                    mine.forEach(a -> counts.merge(String.valueOf(a.getAnswerNumber()), 1L, Long::sum));
                    average = mine.isEmpty() ? null
                            : Math.round(mine.stream().mapToInt(SurveyAnswer::getAnswerNumber).average().orElse(0) * 100) / 100.0;
                }
                case TEXT -> texts = mine.stream().map(SurveyAnswer::getAnswerText).limit(MOST_TEXT_ANSWERS_SHOWN).toList();
            }
            out.add(new QuestionResult(q.getId(), q.getPrompt(), q.getType(), counts, average, texts));
        }
        return new Results(survey, participations.countBySurveyId(id), out);
    }

    private SurveyQuestion buildQuestion(QuestionInput in, int position) {
        if (in.prompt() == null || in.prompt().isBlank()) {
            throw new InvalidInputException("Every question needs wording.");
        }
        SurveyQuestion.Type type;
        try {
            type = SurveyQuestion.Type.valueOf(in.type() == null ? "" : in.type().trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new InvalidInputException("A question is SINGLE choice, MULTI choice, TEXT or a RATING.");
        }
        List<String> options = in.options() == null ? List.of() : in.options().stream()
                .filter(o -> o != null && !o.isBlank()).map(String::trim).distinct().toList();
        if (type == SurveyQuestion.Type.SINGLE || type == SurveyQuestion.Type.MULTI) {
            if (options.size() < 2 || options.size() > MOST_OPTIONS) {
                throw new InvalidInputException("A choice question has 2 to " + MOST_OPTIONS + " options: " + in.prompt().trim());
            }
            if (options.stream().anyMatch(o -> o.contains("\n") || o.length() > 100)) {
                throw new InvalidInputException("Keep each option to one line of 100 characters.");
            }
        } else {
            options = List.of();
        }
        return SurveyQuestion.builder().position(position).prompt(in.prompt().trim()).type(type)
                .options(options.isEmpty() ? null : String.join("\n", options)).required(Boolean.TRUE.equals(in.required())).build();
    }

    private static SurveyAnswer answer(Long surveyId, SurveyQuestion q, Long respondent, String text, Integer number) {
        return SurveyAnswer.builder().surveyId(surveyId).questionId(q.getId()).respondentId(respondent)
                .answerText(text).answerNumber(number).build();
    }

    private static int rating(String value) {
        try {
            int stars = Integer.parseInt(value);
            if (stars >= 1 && stars <= 5) {
                return stars;
            }
        } catch (NumberFormatException ignored) {
            // falls through to the message below
        }
        throw new InvalidInputException("A rating is a whole number from 1 to 5.");
    }

    private static SurveyView view(Survey survey, List<SurveyQuestion> qs, boolean answered, Long responses) {
        return new SurveyView(survey, qs.stream().sorted(Comparator.comparingInt(SurveyQuestion::getPosition))
                .map(q -> new QuestionView(q.getId(), q.getPosition(), q.getPrompt(), q.getType(), q.optionList(), q.isRequired())).toList(),
                answered, responses);
    }

    private static boolean isOpen(Survey survey, LocalDate today) {
        return survey.getStatus() == Survey.Status.OPEN && (survey.getClosesOn() == null || !today.isAfter(survey.getClosesOn()));
    }

    private static boolean reaches(Survey survey, AppUser user) {
        return survey.getTower() == null || survey.getTower().trim().equalsIgnoreCase(user.getTower());
    }

    private Survey visible(AppUser user, Long id) {
        Long communityId = communityOf(user);
        return surveys.findById(id).filter(s -> communityId.equals(s.getCommunityId()))
                .orElseThrow(() -> new ResourceNotFoundException("Survey", id));
    }

    private static Long requireOffice(AppUser user) {
        if (!isOffice(user)) {
            throw new UnauthorizedActionException("Only the society office can do this.");
        }
        return communityOf(user);
    }

    private static Long communityOf(AppUser user) {
        if (user.getCommunity() == null) {
            throw new UnauthorizedActionException("You are not linked to a community");
        }
        return user.getCommunity().getId();
    }

    private static LocalDate parse(String value) {
        try {
            return LocalDate.parse(value.trim());
        } catch (java.time.format.DateTimeParseException e) {
            throw new InvalidInputException("Give the closing date as yyyy-mm-dd.");
        }
    }

    private static String blank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
