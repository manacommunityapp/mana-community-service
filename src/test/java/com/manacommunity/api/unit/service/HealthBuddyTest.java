package com.manacommunity.api.unit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.notification.resident.ResidentNoticeRequested;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.wellness.controller.WellnessApiController;
import com.manacommunity.api.wellness.dto.*;
import com.manacommunity.api.wellness.entity.*;
import com.manacommunity.api.wellness.enums.WellnessEnums.*;
import com.manacommunity.api.wellness.repository.*;
import com.manacommunity.api.wellness.service.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.security.access.prepost.PreAuthorize;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("Health Buddy: meals, challenges and dietitians")
class HealthBuddyTest {

    private static final LocalDate TODAY = LocalDate.now(ZoneId.of("Asia/Kolkata"));

    private final FoodCatalogRepository foods = mock(FoodCatalogRepository.class);
    private final MealLogRepository meals = mock(MealLogRepository.class);
    private final WellnessProfileRepository profiles = mock(WellnessProfileRepository.class);
    private final AccountabilityPartnerRepository partners = mock(AccountabilityPartnerRepository.class);
    private final WellnessService wellness = new WellnessService(profiles, meals, mock(WaterLogRepository.class), foods,
            partners, mock(AccountabilityAlertRepository.class), mock(WorkoutLogRepository.class), mock(FitnessGoalService.class));

    private final WellnessChallengeRepository challenges = mock(WellnessChallengeRepository.class);
    private final ChallengeParticipantRepository joined = mock(ChallengeParticipantRepository.class);
    private final WellnessProviderRepository providers = mock(WellnessProviderRepository.class);
    private final WellnessCommunityService society = new WellnessCommunityService(challenges, joined, providers);

    private final AppUserRepository users = mock(AppUserRepository.class);
    private final WellnessAppointmentRepository appointments = mock(WellnessAppointmentRepository.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final WellnessPlanService plans = new WellnessPlanService(profiles, providers, appointments, wellness, partners, users, events);

    private static FoodCatalog food(String name, String size, String unit, int calories, String protein) {
        return FoodCatalog.builder().name(name).servingSize(size).servingUnit(unit).caloriesPerServing(calories)
                .proteinPerServing(new BigDecimal(protein)).build();
    }

    @BeforeEach
    void setUp() {
        when(foods.findAll()).thenReturn(List.of(
                food("Idli", "2", "pieces", 130, "4.0"), food("Dosa", "1", "piece", 168, "4.0"),
                food("Sambar", "1", "cup", 130, "6.5"), food("Roti", "1", "piece", 120, "3.5"),
                food("Dal Tadka", "1", "cup", 180, "9.0"), food("Chicken Biryani", "1", "plate", 490, "22.0"),
                food("Curd Rice", "1", "cup", 210, "6.0"), food("Rice", "1", "cup", 205, "4.25"),
                food("Masala Chai", "1", "cup", 100, "3.0")));
        when(meals.save(any())).thenAnswer(i -> i.getArgument(0));
        when(challenges.save(any())).thenAnswer(i -> i.getArgument(0));
        when(joined.save(any())).thenAnswer(i -> i.getArgument(0));
        when(providers.save(any())).thenAnswer(i -> i.getArgument(0));
        when(appointments.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
    }

    private AiMealAnalysisResponse read(String text) {
        AiMealAnalysisRequest req = new AiMealAnalysisRequest();
        req.setText(text);
        return wellness.analyzeMeal(req);
    }

    @ParameterizedTest(name = "\"{0}\" is {1} kcal")
    @CsvSource(delimiter = '|', value = {
            "idli | 130", "2 idlis | 130", "3 idlis | 195", "one idly | 65", "4 rotis | 480", "2 chapatis | 240",
            "half a cup of rice | 103", "1 1/2 cups rice | 308", "1.5 cups rice | 308", "a bowl of dal | 180",
            "2 plates idli | 260", "hot chai | 100", "2 glasses chai | 200", "one and a half cups of rice | 308", "2 and half rotis | 300", "idli 2 | 130", "ROTI | 120"})
    void countsWhatWasEaten(String text, int calories) {
        AiMealAnalysisResponse meal = read(text);
        assertThat(meal.getNotFound()).isEmpty();
        assertThat(meal.getItems()).hasSize(1);
        assertThat(meal.getTotalCalories()).isEqualTo(calories);
    }

    @Test
    @DisplayName("A whole sentence is read food by food, and what is unknown gets no numbers")
    void sentence() {
        AiMealAnalysisResponse meal = read("2 idlis, sambar and coffee");
        assertThat(meal.getItems()).extracting(MealItemDto::getFoodName).containsExactly("Idli", "Sambar");
        assertThat(meal.getItems().get(0).getQuantity()).isEqualByComparingTo("2");
        assertThat(meal.getTotalCalories()).isEqualTo(260);
        assertThat(meal.getTotalProtein()).isEqualByComparingTo("10.5");
        assertThat(meal.getNotFound()).containsExactly(new UnknownFoodDto("coffee", List.of()));
        assertThat(meal.getConfidence()).isNull();
        assertThat(meal.getSuggestions()).isNull();
    }

    @Test
    @DisplayName("Half of the next food is not added to the one before it")
    void halfOfTheNextFood() {
        assertThat(read("2 rotis and half a cup of rice").getItems()).extracting(MealItemDto::getCalories).containsExactly(240, 103);
        assertThat(read("roti and half dosa").getItems()).extracting(MealItemDto::getCalories).containsExactly(120, 84);
    }

    @ParameterizedTest(name = "\"{0}\" is not guessed")
    @ValueSource(strings = {"veg biryani", "masala dosa", "biryani", "200 g rice", "200g rice", "5000 rotis", "0 rotis", "2 pieces of rice", "pizza"})
    void neverGuesses(String text) {
        AiMealAnalysisResponse meal = read(text);
        assertThat(meal.getItems()).isEmpty();
        assertThat(meal.getTotalCalories()).isZero();
        assertThat(meal.getNotFound()).hasSize(1);
    }

    @Test
    @DisplayName("Close names are offered for a food that is not found")
    void similar() {
        assertThat(read("veg biryani").getNotFound().get(0).similar()).containsExactly("Chicken Biryani");
        assertThat(read("200 g rice").getNotFound().get(0).similar()).containsExactly("Rice");
    }

    @Test
    @DisplayName("Nothing typed, or only a photo, is refused instead of answered with a made-up meal")
    void nothingTyped() {
        assertThatThrownBy(() -> read(" ")).hasMessage("Type what you ate.");
        AiMealAnalysisRequest photo = new AiMealAnalysisRequest();
        photo.setPhotoBase64("abc");
        assertThatThrownBy(() -> wellness.analyzeMeal(photo)).hasMessageContaining("Photos can't be read yet");
    }

    @Test
    @DisplayName("The meal the phone sends is accepted, and its total comes from its foods")
    void phoneMeal() throws Exception {
        ObjectMapper json = Jackson2ObjectMapperBuilder.json().build();
        MealLogDto sent = json.readValue("""
                {"mealType":"LUNCH","mealDate":"2026-12-25","mealTime":"13:05:00","sourceType":"FOOD_DATABASE","originalInput":"2 rotis and pickle",
                 "totalCalories":1,"items":[{"foodName":"Roti","quantity":2,"unit":"piece","calories":240,"protein":7},
                 {"foodName":"Pickle","quantity":1,"unit":"serving","calories":30}]}""", MealLogDto.class);
        MealLogDto saved = wellness.logMeal(1L, sent);
        assertThat(saved.getMealTime()).isEqualTo(LocalTime.of(13, 5));
        assertThat(saved.getTotalCalories()).isEqualTo(270);
        assertThat(saved.getTotalProtein()).isEqualByComparingTo("7");
        assertThat(saved.getItems()).extracting(MealItemDto::getFoodName).containsExactly("Roti", "Pickle");
    }

    @Test
    @DisplayName("A food without a name or calories is refused")
    void incompleteMeal() {
        assertThatThrownBy(() -> wellness.logMeal(1L, meal(MealItemDto.builder().calories(10).build()))).hasMessage("Each food needs a name.");
        assertThatThrownBy(() -> wellness.logMeal(1L, meal(MealItemDto.builder().foodName("Roti").build()))).hasMessageContaining("Enter calories");
        assertThatThrownBy(() -> wellness.logMeal(1L, MealLogDto.builder().mealType(MealType.LUNCH).build())).hasMessage("Add at least one food.");
        verify(meals, never()).save(any());
    }

    private static MealLogDto meal(MealItemDto item) {
        return MealLogDto.builder().mealType(MealType.LUNCH).items(List.of(item)).build();
    }

    @Test
    @DisplayName("The daily summary works for a profile saved without a calorie target")
    void noCalorieTarget() {
        when(profiles.findByUserId(1L)).thenReturn(Optional.of(WellnessProfile.builder().userId(1L).build()));
        assertThat(wellness.getDailySummary(1L, TODAY).getCalorieTarget()).isEqualTo(2000);
    }

    // ── Challenges ──

    private static WellnessChallenge challenge(long id, Long community, int startsIn, int endsIn) {
        return WellnessChallenge.builder().id(id).title("Walk").challengeType(ChallengeType.WALKING).status(ChallengeStatus.UPCOMING)
                .communityId(community).startDate(TODAY.plusDays(startsIn)).endDate(TODAY.plusDays(endsIn)).targetValue(100).build();
    }

    private static WellnessChallengeDto form() {
        return WellnessChallengeDto.builder().title(" Walk ").challengeType(ChallengeType.WALKING).startDate(TODAY)
                .endDate(TODAY.plusDays(7)).targetValue(100).targetUnit("km").communityId(99L).build();
    }

    @Test
    @DisplayName("An admin's challenge belongs to their own society and is running from its start date")
    void createChallenge() {
        WellnessChallengeDto made = society.create(1L, 5L, form());
        assertThat(made.getCommunityId()).isEqualTo(5L);
        assertThat(made.getTitle()).isEqualTo("Walk");
        assertThat(made.getStatus()).isEqualTo(ChallengeStatus.ACTIVE);
        WellnessChallengeDto backwards = form();
        backwards.setEndDate(TODAY.minusDays(1));
        assertThatThrownBy(() -> society.create(1L, 5L, backwards)).hasMessageContaining("end date");
        assertThatThrownBy(() -> society.create(1L, null, form())).hasMessageContaining("society");
    }

    @Test
    @DisplayName("The list says whether I joined, and sorts challenges by their dates")
    void listChallenges() {
        WellnessChallenge running = challenge(1, 5L, -1, 5);
        when(challenges.findVisibleTo(5L)).thenReturn(List.of(running, challenge(2, 5L, 2, 5), challenge(3, null, -9, -2)));
        when(joined.findByChallengeIdIn(any())).thenReturn(List.of(
                ChallengeParticipant.builder().challenge(running).userId(7L).currentProgress(40).build(),
                ChallengeParticipant.builder().challenge(running).userId(8L).currentProgress(10).build()));
        List<WellnessChallengeDto> all = society.challenges(7L, 5L, null);
        assertThat(all).extracting(WellnessChallengeDto::getStatus)
                .containsExactly(ChallengeStatus.ACTIVE, ChallengeStatus.UPCOMING, ChallengeStatus.COMPLETED);
        assertThat(all.get(0).getJoined()).isTrue();
        assertThat(all.get(0).getMyProgress()).isEqualTo(40);
        assertThat(all.get(0).getParticipantCount()).isEqualTo(2);
        assertThat(all.get(1).getJoined()).isFalse();
        assertThat(society.challenges(7L, 5L, ChallengeStatus.UPCOMING)).hasSize(1);
    }

    @Test
    @DisplayName("Another society's challenge can't be joined, changed or cancelled")
    void otherSociety() {
        when(challenges.findById(1L)).thenReturn(Optional.of(challenge(1, 6L, -1, 5)));
        assertThatThrownBy(() -> society.join(7L, 5L, 1L)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> society.updateProgress(7L, 5L, 1L, 5)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> society.cancel(5L, 1L)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("A challenge shared with every society can't be cancelled by one of them")
    void sharedChallenge() {
        when(challenges.findById(1L)).thenReturn(Optional.of(challenge(1, null, -1, 5)));
        assertThat(society.join(7L, 5L, 1L).getUserId()).isEqualTo(7L);
        assertThatThrownBy(() -> society.cancel(5L, 1L)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("A full or finished challenge can't be joined, and nobody joins twice")
    void joinRules() {
        WellnessChallenge full = challenge(1, 5L, -1, 5);
        full.setMaxParticipants(1);
        when(challenges.findById(1L)).thenReturn(Optional.of(full));
        when(challenges.findById(2L)).thenReturn(Optional.of(challenge(2, 5L, -9, -1)));
        when(joined.findByChallengeId(1L)).thenReturn(List.of(ChallengeParticipant.builder().userId(8L).build()));
        assertThatThrownBy(() -> society.join(7L, 5L, 1L)).hasMessage("This challenge is full.");
        assertThatThrownBy(() -> society.join(8L, 5L, 1L)).hasMessageContaining("already joined");
        assertThatThrownBy(() -> society.join(7L, 5L, 2L)).hasMessage("This challenge has ended.");
    }

    @Test
    @DisplayName("Reaching the target earns the badge, and correcting a mistake takes it back")
    void progress() {
        WellnessChallenge running = challenge(1, 5L, -1, 5);
        when(challenges.findById(1L)).thenReturn(Optional.of(running));
        when(joined.findByChallengeIdAndUserId(1L, 7L)).thenReturn(Optional.of(
                ChallengeParticipant.builder().challenge(running).userId(7L).currentProgress(0).build()));
        assertThat(society.updateProgress(7L, 5L, 1L, 100).getBadgeEarned()).isTrue();
        ChallengeParticipantDto corrected = society.updateProgress(7L, 5L, 1L, 10);
        assertThat(corrected.getBadgeEarned()).isFalse();
        assertThat(corrected.getCompletedDate()).isNull();
        assertThatThrownBy(() -> society.updateProgress(7L, 5L, 1L, -1)).isInstanceOf(IllegalArgumentException.class);
    }

    // ── Dietitians ──

    private static WellnessProvider provider(long id, Long community) {
        return WellnessProvider.builder().id(id).name("Meena").providerType(WellnessProviderType.DIETITIAN).phone("080-1")
                .communityId(community).active(true).availableOnline(true).availableInPerson(false).build();
    }

    @Test
    @DisplayName("A society sees its own dietitians, and an admin can't mark one as verified or rated")
    void providers() {
        when(providers.findByActiveTrue()).thenReturn(List.of(provider(1, 5L), provider(2, 6L), provider(3, null)));
        assertThat(society.providers(5L, null)).extracting(WellnessProviderDto::getId).containsExactly(1L, 3L);
        assertThat(society.providers(5L, WellnessProviderType.GYM)).isEmpty();
        WellnessProviderDto added = society.addProvider(5L, WellnessProviderDto.builder().name("Meena").phone("080-1")
                .providerType(WellnessProviderType.DIETITIAN).availableOnline(true).verified(true).rating(BigDecimal.TEN).communityId(6L).build());
        assertThat(added.getVerified()).isFalse();
        assertThat(added.getRating()).isNull();
        assertThat(added.getCommunityId()).isEqualTo(5L);
        when(providers.findById(2L)).thenReturn(Optional.of(provider(2, 6L)));
        assertThatThrownBy(() -> society.removeProvider(5L, 2L)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("A booking is a request to the society's admins, and says so when there is nobody to tell")
    void booking() {
        when(providers.findById(1L)).thenReturn(Optional.of(provider(1, 5L)));
        var request = new WellnessPlanService.BookingRequest(1L, TODAY.plusDays(1).toString(), "10:00", "ONLINE");
        var unseen = plans.book(7L, 5L, request);
        assertThat(unseen.status()).isEqualTo("REQUESTED");
        assertThat(unseen.officeTold()).isFalse();
        assertThat(unseen.providerPhone()).isEqualTo("080-1");
        verifyNoInteractions(events);

        AppUser admin = new AppUser();
        admin.setId(50L);
        when(users.findByCommunityIdAndUserRoleName(5L, "ADMIN")).thenReturn(List.of(admin));
        when(users.findByCommunityIdAndUserRoleName(5L, "COMMUNITY_ADMIN")).thenReturn(List.of(admin));
        assertThat(plans.book(7L, 5L, request).officeTold()).isTrue();
        verify(events, times(1)).publishEvent(any(ResidentNoticeRequested.class));
    }

    @Test
    @DisplayName("Only admins can add or remove challenges and dietitians")
    void adminOnly() {
        List<String> guarded = Arrays.stream(WellnessApiController.class.getMethods())
                .filter(m -> m.isAnnotationPresent(PreAuthorize.class) && m.getAnnotation(PreAuthorize.class).value().contains("COMMUNITY_ADMIN"))
                .map(java.lang.reflect.Method::getName).toList();
        assertThat(guarded).containsExactlyInAnyOrder("createChallenge", "cancelChallenge", "addProvider", "removeProvider");
    }
}
