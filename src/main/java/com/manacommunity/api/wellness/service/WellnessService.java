package com.manacommunity.api.wellness.service;

import com.manacommunity.api.wellness.dto.*;
import com.manacommunity.api.wellness.entity.*;
import com.manacommunity.api.wellness.enums.WellnessEnums.*;
import com.manacommunity.api.wellness.repository.*;
import com.manacommunity.api.wellness.repository.WorkoutLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class WellnessService {

    private static final Map<String, BigDecimal> JUNK_FOOD_SCORES = Map.ofEntries(
        Map.entry("pizza", new BigDecimal("0.90")), Map.entry("burger", new BigDecimal("0.90")),
        Map.entry("fries", new BigDecimal("0.85")), Map.entry("french fries", new BigDecimal("0.90")),
        Map.entry("chips", new BigDecimal("0.80")), Map.entry("donut", new BigDecimal("0.90")),
        Map.entry("nuggets", new BigDecimal("0.85")), Map.entry("hotdog", new BigDecimal("0.85")),
        Map.entry("soda", new BigDecimal("0.75")), Map.entry("cola", new BigDecimal("0.75")),
        Map.entry("candy", new BigDecimal("0.85")), Map.entry("cake", new BigDecimal("0.65")),
        Map.entry("cookie", new BigDecimal("0.65")), Map.entry("ice cream", new BigDecimal("0.70")),
        Map.entry("deep fried", new BigDecimal("0.80")),
        Map.entry("vada pav", new BigDecimal("0.80")), Map.entry("pav bhaji", new BigDecimal("0.75")),
        Map.entry("samosa", new BigDecimal("0.75")), Map.entry("kachori", new BigDecimal("0.80")),
        Map.entry("jalebi", new BigDecimal("0.85")), Map.entry("gulab jamun", new BigDecimal("0.85")),
        Map.entry("namkeen", new BigDecimal("0.70"))
    );
    private static final BigDecimal JUNK_THRESHOLD = new BigDecimal("0.60");

    private final WellnessProfileRepository profileRepository;
    private final MealLogRepository mealLogRepository;
    private final WaterLogRepository waterLogRepository;
    private final FoodCatalogRepository foodCatalogRepository;
    private final AccountabilityPartnerRepository partnerRepository;
    private final AccountabilityAlertRepository alertRepository;
    private final WorkoutLogRepository workoutLogRepository;
    private final FitnessGoalService fitnessGoalService;

    // ── Profile ──

    public WellnessProfileDto getProfile(Long userId) {
        return profileRepository.findByUserId(userId)
                .map(this::toProfileDto)
                .orElse(WellnessProfileDto.builder().userId(userId).build());
    }

    @Transactional
    public WellnessProfileDto saveProfile(Long userId, WellnessProfileDto dto) {
        WellnessProfile profile = profileRepository.findByUserId(userId)
                .orElse(WellnessProfile.builder().userId(userId).build());
        profile.setHeightCm(dto.getHeightCm());
        profile.setWeightKg(dto.getWeightKg());
        profile.setTargetWeightKg(dto.getTargetWeightKg());
        profile.setAge(dto.getAge());
        profile.setGender(dto.getGender());
        profile.setActivityLevel(dto.getActivityLevel());
        profile.setGoalType(dto.getGoalType());
        profile.setCoachingStyle(dto.getCoachingStyle());
        profile.setDailyCalorieTarget(dto.getDailyCalorieTarget());
        profile.setDailyProteinTarget(dto.getDailyProteinTarget());
        profile.setDailyCarbsTarget(dto.getDailyCarbsTarget());
        profile.setDailyFatTarget(dto.getDailyFatTarget());
        profile.setDailyWaterTargetMl(dto.getDailyWaterTargetMl());
        profile.setSharingPreference(dto.getSharingPreference());
        profile.setDietaryRestrictions(dto.getDietaryRestrictions());
        profile.setAllergies(dto.getAllergies());
        profile.setHealthConditions(dto.getHealthConditions());
        WellnessProfile saved = profileRepository.save(profile);
        // Auto-log body metric whenever weight is updated via profile
        if (dto.getWeightKg() != null) {
            fitnessGoalService.autoLogWeightFromProfile(userId, saved.getWeightKg(), saved.getHeightCm());
        }
        return toProfileDto(saved);
    }

    // ── Meals ──

    public List<MealLogDto> getMealsForDate(Long userId, LocalDate date) {
        return mealLogRepository.findByUserIdAndMealDateOrderByMealTimeDesc(userId, date)
                .stream().map(this::toMealLogDto).collect(Collectors.toList());
    }

    public List<MealLogDto> getMealsForRange(Long userId, LocalDate start, LocalDate end) {
        return mealLogRepository.findByUserIdAndMealDateBetweenOrderByMealDateDescMealTimeDesc(userId, start, end)
                .stream().map(this::toMealLogDto).collect(Collectors.toList());
    }

    @Transactional
    public MealLogDto logMeal(Long userId, MealLogDto dto) {
        checkMeal(dto);
        List<MealItemDto> foods = dto.getItems();
        MealLog mealLog = MealLog.builder()
                .userId(userId)
                .mealType(dto.getMealType())
                .mealDate(dto.getMealDate() != null ? dto.getMealDate() : LocalDate.now(WellnessPlanService.IST))
                .mealTime(dto.getMealTime() != null ? dto.getMealTime() : LocalTime.now(WellnessPlanService.IST))
                .sourceType(dto.getSourceType())
                .originalInput(dto.getOriginalInput())
                .photoUrl(dto.getPhotoUrl())
                .totalCalories(foods.stream().mapToInt(MealItemDto::getCalories).sum())
                .totalProtein(sum(foods, MealItemDto::getProtein))
                .totalCarbs(sum(foods, MealItemDto::getCarbs))
                .totalFat(sum(foods, MealItemDto::getFat))
                .totalFiber(sum(foods, MealItemDto::getFiber))
                .aiConfidence(dto.getAiConfidence())
                .status(dto.getStatus() != null ? dto.getStatus() : MealLogStatus.CONFIRMED)
                .notes(dto.getNotes())
                .build();

        BigDecimal junkScore = detectJunkFoodScore(dto.getItems(), dto.getOriginalInput());
        mealLog.setJunkFoodScore(junkScore);
        mealLog.setIsJunkFood(junkScore.compareTo(JUNK_THRESHOLD) >= 0);

        for (MealItemDto itemDto : foods) {
            MealItem item = MealItem.builder()
                    .mealLog(mealLog)
                    .foodName(itemDto.getFoodName())
                    .foodNameLocal(itemDto.getFoodNameLocal())
                    .quantity(itemDto.getQuantity())
                    .unit(itemDto.getUnit())
                    .calories(itemDto.getCalories())
                    .protein(itemDto.getProtein())
                    .carbs(itemDto.getCarbs())
                    .fat(itemDto.getFat())
                    .fiber(itemDto.getFiber())
                    .foodCatalogId(itemDto.getFoodCatalogId())
                    .build();
            mealLog.getItems().add(item);
        }

        MealLogDto saved = toMealLogDto(mealLogRepository.save(mealLog));
        if (Boolean.TRUE.equals(mealLog.getIsJunkFood())) {
            createJunkFoodAlert(userId, saved);
        }
        return saved;
    }

    @Transactional
    public void deleteMealLog(Long userId, Long mealLogId) {
        mealLogRepository.findById(mealLogId)
                .filter(m -> m.getUserId().equals(userId))
                .ifPresent(mealLogRepository::delete);
    }

    // ── Daily Summary ──

    public DailyNutritionSummaryDto getDailySummary(Long userId, LocalDate date) {
        List<MealLog> meals = mealLogRepository.findByUserIdAndMealDateOrderByMealTimeDesc(userId, date);
        WellnessProfile profile = profileRepository.findByUserId(userId).orElse(null);
        Integer waterTotal = waterLogRepository.getTotalWaterForDate(userId, date);

        int totalCalories = meals.stream().mapToInt(m -> m.getTotalCalories() != null ? m.getTotalCalories() : 0).sum();
        BigDecimal totalProtein = meals.stream().map(m -> m.getTotalProtein() != null ? m.getTotalProtein() : BigDecimal.ZERO).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalCarbs = meals.stream().map(m -> m.getTotalCarbs() != null ? m.getTotalCarbs() : BigDecimal.ZERO).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalFat = meals.stream().map(m -> m.getTotalFat() != null ? m.getTotalFat() : BigDecimal.ZERO).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalFiber = meals.stream().map(m -> m.getTotalFiber() != null ? m.getTotalFiber() : BigDecimal.ZERO).reduce(BigDecimal.ZERO, BigDecimal::add);

        Integer caloriesBurned = workoutLogRepository.getTotalCaloriesBurnedForDate(userId, date);
        Integer workoutCount = workoutLogRepository.getWorkoutCountForDate(userId, date);
        int netCalories = totalCalories - (caloriesBurned != null ? caloriesBurned : 0);

        return DailyNutritionSummaryDto.builder()
                .date(date)
                .totalCalories(totalCalories)
                .calorieTarget(profile != null && profile.getDailyCalorieTarget() != null ? profile.getDailyCalorieTarget() : 2000)
                .totalProtein(totalProtein)
                .totalCarbs(totalCarbs)
                .totalFat(totalFat)
                .totalFiber(totalFiber)
                .totalWaterMl(waterTotal)
                .waterTargetMl(profile != null && profile.getDailyWaterTargetMl() != null ? profile.getDailyWaterTargetMl() : 2500)
                .mealCount(meals.size())
                .meals(meals.stream().map(this::toMealLogDto).collect(Collectors.toList()))
                .caloriesBurned(caloriesBurned != null ? caloriesBurned : 0)
                .netCalories(netCalories)
                .workoutCount(workoutCount != null ? workoutCount : 0)
                .build();
    }

    // ── Water ──

    public List<WaterLogDto> getWaterLogsForDate(Long userId, LocalDate date) {
        return waterLogRepository.findByUserIdAndLogDateOrderByLogTimeDesc(userId, date)
                .stream().map(this::toWaterLogDto).collect(Collectors.toList());
    }

    @Transactional
    public WaterLogDto logWater(Long userId, WaterLogDto dto) {
        if (dto == null || dto.getAmountMl() == null || dto.getAmountMl() <= 0 || dto.getAmountMl() > 5000) {
            throw new IllegalArgumentException("Enter an amount between 1 and 5000 ml.");
        }
        WaterLog log = WaterLog.builder()
                .userId(userId)
                .logDate(dto.getLogDate() != null ? dto.getLogDate() : LocalDate.now())
                .logTime(dto.getLogTime() != null ? dto.getLogTime() : LocalTime.now())
                .amountMl(dto.getAmountMl())
                .notes(dto.getNotes())
                .build();
        return toWaterLogDto(waterLogRepository.save(log));
    }

    // ── Food Catalog ──

    public List<FoodCatalog> searchFood(String query) {
        return foodCatalogRepository.searchByName(query);
    }

    // ── Mappers ──

    private WellnessProfileDto toProfileDto(WellnessProfile p) {
        return WellnessProfileDto.builder()
                .id(p.getId()).userId(p.getUserId())
                .heightCm(p.getHeightCm()).weightKg(p.getWeightKg()).targetWeightKg(p.getTargetWeightKg())
                .age(p.getAge()).gender(p.getGender())
                .activityLevel(p.getActivityLevel()).goalType(p.getGoalType()).coachingStyle(p.getCoachingStyle())
                .dailyCalorieTarget(p.getDailyCalorieTarget()).dailyProteinTarget(p.getDailyProteinTarget())
                .dailyCarbsTarget(p.getDailyCarbsTarget()).dailyFatTarget(p.getDailyFatTarget())
                .dailyWaterTargetMl(p.getDailyWaterTargetMl())
                .sharingPreference(p.getSharingPreference())
                .dietaryRestrictions(p.getDietaryRestrictions()).allergies(p.getAllergies()).healthConditions(p.getHealthConditions())
                .build();
    }

    private MealLogDto toMealLogDto(MealLog m) {
        return MealLogDto.builder()
                .id(m.getId()).userId(m.getUserId())
                .mealType(m.getMealType()).mealDate(m.getMealDate()).mealTime(m.getMealTime())
                .sourceType(m.getSourceType()).originalInput(m.getOriginalInput()).photoUrl(m.getPhotoUrl())
                .totalCalories(m.getTotalCalories()).totalProtein(m.getTotalProtein())
                .totalCarbs(m.getTotalCarbs()).totalFat(m.getTotalFat()).totalFiber(m.getTotalFiber())
                .aiConfidence(m.getAiConfidence()).junkFoodScore(m.getJunkFoodScore()).isJunkFood(m.getIsJunkFood())
                .status(m.getStatus()).notes(m.getNotes())
                .items(m.getItems() != null ? m.getItems().stream().map(this::toMealItemDto).collect(Collectors.toList()) : List.of())
                .build();
    }

    private MealItemDto toMealItemDto(MealItem i) {
        return MealItemDto.builder()
                .id(i.getId()).foodName(i.getFoodName()).foodNameLocal(i.getFoodNameLocal())
                .quantity(i.getQuantity()).unit(i.getUnit())
                .calories(i.getCalories()).protein(i.getProtein()).carbs(i.getCarbs()).fat(i.getFat()).fiber(i.getFiber())
                .foodCatalogId(i.getFoodCatalogId())
                .build();
    }

    private WaterLogDto toWaterLogDto(WaterLog w) {
        return WaterLogDto.builder()
                .id(w.getId()).userId(w.getUserId())
                .logDate(w.getLogDate()).logTime(w.getLogTime())
                .amountMl(w.getAmountMl()).notes(w.getNotes())
                .build();
    }

    // ── Junk Food Detection ──

    private BigDecimal detectJunkFoodScore(List<MealItemDto> items, String originalInput) {
        String searchText = (originalInput != null ? originalInput.toLowerCase() : "") + " " +
                (items != null ? items.stream().map(i -> i.getFoodName().toLowerCase()).collect(Collectors.joining(" ")) : "");
        return JUNK_FOOD_SCORES.entrySet().stream()
                .filter(e -> searchText.contains(e.getKey()))
                .map(Map.Entry::getValue)
                .max(BigDecimal::compareTo)
                .orElse(BigDecimal.ZERO);
    }

    private void createJunkFoodAlert(Long userId, MealLogDto meal) {
        List<AccountabilityPartner> activePartners = partnerRepository.findByUserIdAndActiveTrue(userId).stream()
                .filter(p -> p.getConsentStatus() == ConsentStatus.ACCEPTED)
                .toList();
        if (activePartners.isEmpty()) return;

        String foodNames = meal.getItems() != null
                ? meal.getItems().stream().map(MealItemDto::getFoodName).collect(Collectors.joining(", "))
                : "unknown foods";
        int scorePercent = meal.getJunkFoodScore() != null
                ? meal.getJunkFoodScore().multiply(new BigDecimal("100")).intValue() : 0;

        for (AccountabilityPartner partner : activePartners) {
            alertRepository.save(AccountabilityAlert.builder()
                    .userId(userId)
                    .partnerUserId(partner.getPartnerUserId())
                    .alertType(AlertType.JUNK_FOOD)
                    .triggeredAt(LocalDateTime.now())
                    .message(String.format("Junk food detected: %s (score %d%%)", foodNames, scorePercent))
                    .isRead(false)
                    .build());
        }
    }

    // ── Alerts ──

    public List<AccountabilityAlertDto> getAlerts(Long userId) {
        return alertRepository.findByUserIdOrderByTriggeredAtDesc(userId)
                .stream().map(this::toAlertDto).collect(Collectors.toList());
    }

    @Transactional
    public void markAlertRead(Long userId, Long alertId) {
        alertRepository.findById(alertId)
                .filter(a -> a.getUserId().equals(userId))
                .ifPresent(a -> { a.setIsRead(true); alertRepository.save(a); });
    }

    @Transactional
    public AccountabilityAlertDto createAlert(Long userId, Map<String, Object> req) {
        String alertTypeStr = req.get("alertType") != null ? req.get("alertType").toString() : "JUNK_FOOD";
        AlertType type;
        try {
            type = AlertType.valueOf(alertTypeStr.toUpperCase());
        } catch (Exception e) {
            type = AlertType.JUNK_FOOD;
        }
        String message = req.get("message") != null ? req.get("message").toString() : "";
        Object data = req.get("data");
        String dataJson = null;
        if (data != null) {
            try {
                dataJson = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(data);
            } catch (Exception ignored) {}
        }
        AccountabilityAlert alert = AccountabilityAlert.builder()
                .userId(userId)
                .alertType(type)
                .triggeredAt(LocalDateTime.now())
                .message(message)
                .dataJson(dataJson)
                .isRead(false)
                .build();
        return toAlertDto(alertRepository.save(alert));
    }

    /** Looks the typed foods up in the food list. Foods that are not there come back as not found, with no numbers. */
    public AiMealAnalysisResponse analyzeMeal(AiMealAnalysisRequest req) {
        String text = req.getText() == null ? "" : req.getText().trim();
        if (text.isEmpty()) {
            throw new IllegalArgumentException(req.getPhotoBase64() == null || req.getPhotoBase64().isBlank()
                    ? "Type what you ate." : "Photos can't be read yet. Please type what you ate.");
        }
        if (text.length() > 1000) throw new IllegalArgumentException("Please keep the description under 1000 characters.");
        MealTextReader.Reading reading = MealTextReader.read(text, foodCatalogRepository.findAll());
        List<MealItemDto> items = reading.items();
        BigDecimal junkScore = detectJunkFoodScore(items, text);
        boolean isJunk = junkScore.compareTo(JUNK_THRESHOLD) >= 0;
        return AiMealAnalysisResponse.builder()
                .items(items)
                .notFound(reading.notFound())
                .totalCalories(items.stream().mapToInt(MealItemDto::getCalories).sum())
                .totalProtein(sum(items, MealItemDto::getProtein))
                .totalCarbs(sum(items, MealItemDto::getCarbs))
                .totalFat(sum(items, MealItemDto::getFat))
                .totalFiber(sum(items, MealItemDto::getFiber))
                .suggestions(isJunk ? "Consider balancing with fresh salads or higher fiber foods." : null)
                .junkFoodScore(junkScore)
                .isJunkFood(isJunk)
                .build();
    }

    private static BigDecimal sum(List<MealItemDto> items, Function<MealItemDto, BigDecimal> value) {
        return items.stream().map(value).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Names and amounts are required: a food saved without them would show as a blank line in the journal. */
    private static void checkMeal(MealLogDto dto) {
        if (dto.getMealType() == null) throw new IllegalArgumentException("Choose breakfast, lunch, dinner or snack.");
        if (dto.getItems() == null || dto.getItems().isEmpty()) throw new IllegalArgumentException("Add at least one food.");
        if (dto.getOriginalInput() != null && dto.getOriginalInput().length() > 1000) {
            throw new IllegalArgumentException("Please keep the description under 1000 characters.");
        }
        for (MealItemDto item : dto.getItems()) {
            if (item.getFoodName() == null || item.getFoodName().isBlank() || item.getFoodName().length() > 255) {
                throw new IllegalArgumentException("Each food needs a name.");
            }
            if (item.getCalories() == null || item.getCalories() < 0 || item.getCalories() > 10000) {
                throw new IllegalArgumentException("Enter calories between 0 and 10000 for " + item.getFoodName() + ".");
            }
            if (Stream.of(item.getProtein(), item.getCarbs(), item.getFat(), item.getFiber()).filter(Objects::nonNull)
                    .anyMatch(g -> g.signum() < 0 || g.compareTo(BigDecimal.valueOf(1000)) > 0)) {
                throw new IllegalArgumentException("Enter protein, carbs, fat and fiber between 0 and 1000 g for " + item.getFoodName() + ".");
            }
        }
    }

    private AccountabilityAlertDto toAlertDto(AccountabilityAlert a) {
        return AccountabilityAlertDto.builder()
                .id(a.getId()).alertType(a.getAlertType()).partnerUserId(a.getPartnerUserId())
                .triggeredAt(a.getTriggeredAt()).message(a.getMessage())
                .isRead(a.getIsRead()).dataJson(a.getDataJson())
                .build();
    }
}
