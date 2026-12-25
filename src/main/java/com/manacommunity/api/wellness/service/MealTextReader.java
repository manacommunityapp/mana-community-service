package com.manacommunity.api.wellness.service;

import com.manacommunity.api.wellness.dto.MealItemDto;
import com.manacommunity.api.wellness.dto.UnknownFoodDto;
import com.manacommunity.api.wellness.entity.FoodCatalog;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Reads "2 idlis, sambar and a cup of rice" into foods from the food list.
 * Anything it does not know is handed back as unknown. It never makes up a calorie figure.
 */
final class MealTextReader {

    record Reading(List<MealItemDto> items, List<UnknownFoodDto> notFound) {}

    private static final Pattern BETWEEN_FOODS = Pattern.compile("[,;+&\\n]|\\b(?:and|with|plus)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern AND_A_HALF = Pattern.compile(
            "(?<=\\d|\\b(?:one|two|three|four|five|six))\\s+(?:and|&)\\s+(?:a\\s+)?half\\s+", Pattern.CASE_INSENSITIVE);
    private static final Pattern NUMBER = Pattern.compile("\\d+(\\.\\d+)?|\\d+/\\d+");
    private static final Pattern WEIGHT = Pattern.compile("(\\d+(\\.\\d+)?)?(g|gm|gram|kg|ml|l|litre|liter|oz)");
    private static final Map<String, String> NUMBER_WORDS = Map.ofEntries(
            Map.entry("a", "1"), Map.entry("an", "1"), Map.entry("one", "1"), Map.entry("two", "2"), Map.entry("three", "3"),
            Map.entry("four", "4"), Map.entry("five", "5"), Map.entry("six", "6"), Map.entry("half", "1/2"));
    private static final Set<String> CONTAINERS = Set.of("cup", "bowl", "katori", "plate", "glass", "serving");
    private static final Set<String> PIECES = Set.of("piece", "pc", "slice");
    private static final Set<String> FILLER = Set.of("of", "hot", "fresh", "homemade", "plain", "some", "the");
    /** Other everyday names for a food in the list. Only names that mean the same dish belong here. */
    private static final Map<String, String> SAME_FOOD = Map.ofEntries(
            Map.entry("idly", "idli"), Map.entry("dosai", "dosa"), Map.entry("sambhar", "sambar"),
            Map.entry("chapati", "roti"), Map.entry("chapathi", "roti"), Map.entry("chappati", "roti"), Map.entry("phulka", "roti"),
            Map.entry("dal", "dal tadka"), Map.entry("daal", "dal tadka"), Map.entry("dhal", "dal tadka"),
            Map.entry("tea", "masala chai"), Map.entry("chai", "masala chai"),
            Map.entry("egg", "boiled egg"), Map.entry("yogurt", "curd"), Map.entry("yoghurt", "curd"), Map.entry("dahi", "curd"),
            Map.entry("white rice", "rice"), Map.entry("steamed rice", "rice"), Map.entry("boiled rice", "rice"),
            Map.entry("cooked rice", "rice"), Map.entry("wada pav", "vada pav"));
    private static final BigDecimal MOST = BigDecimal.valueOf(50);

    private MealTextReader() {}

    static Reading read(String text, List<FoodCatalog> catalog) {
        List<MealItemDto> items = new ArrayList<>();
        List<UnknownFoodDto> notFound = new ArrayList<>();
        // "one and a half cups" is one amount, not two foods
        for (String part : BETWEEN_FOODS.split(AND_A_HALF.matcher(text).replaceAll(" 1/2 "))) {
            if (!part.isBlank()) readOne(part.trim(), catalog, items, notFound);
        }
        return new Reading(items, notFound);
    }

    private static void readOne(String part, List<FoodCatalog> catalog, List<MealItemDto> items, List<UnknownFoodDto> notFound) {
        BigDecimal amount = null;
        String unit = null;
        boolean weighed = false;
        boolean onlyArticle = false; // "half a cup" is a half, not one and a half
        List<String> name = new ArrayList<>();
        for (String word : words(part)) {
            String number = NUMBER_WORDS.getOrDefault(word, word);
            if (NUMBER.matcher(number).matches()) {
                boolean article = word.equals("a") || word.equals("an");
                BigDecimal n = number(number);
                if (amount == null || onlyArticle) amount = n;
                else if (!article) amount = amount.add(n); // "1 1/2"
                onlyArticle = article && (onlyArticle || amount == n);
            } else if (WEIGHT.matcher(word).matches()) {
                weighed = true;
            } else if (unit == null && (CONTAINERS.contains(word) || PIECES.contains(word))) {
                unit = PIECES.contains(word) ? "piece" : word;
            } else if (!FILLER.contains(word)) {
                name.add(word);
            }
        }
        FoodCatalog food = name.isEmpty() ? null : find(name, catalog);
        BigDecimal servings = food == null || weighed || food.getCaloriesPerServing() == null ? null : servings(food, amount, unit);
        if (servings == null || servings.signum() <= 0 || servings.compareTo(MOST) > 0) {
            notFound.add(new UnknownFoodDto(part, food != null ? List.of(food.getName()) : similar(name, catalog)));
        } else {
            items.add(item(food, servings));
        }
    }

    private static List<String> words(String text) {
        return Arrays.stream(text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{M}\\p{N}./]+"))
                .map(w -> w.replaceAll("^[./]+|[./]+$", ""))
                .filter(w -> !w.isEmpty())
                .map(w -> w.endsWith("sses") ? w.substring(0, w.length() - 2) : w)
                .map(w -> w.length() > 3 && w.endsWith("s") && !w.endsWith("ss") ? w.substring(0, w.length() - 1) : w)
                .toList();
    }

    private static BigDecimal number(String n) {
        int slash = n.indexOf('/');
        if (slash < 0) return new BigDecimal(n);
        BigDecimal below = new BigDecimal(n.substring(slash + 1));
        return below.signum() == 0 ? BigDecimal.ZERO : new BigDecimal(n.substring(0, slash)).divide(below, 2, RoundingMode.HALF_UP);
    }

    private static FoodCatalog find(List<String> name, List<FoodCatalog> catalog) {
        Set<String> wanted = new LinkedHashSet<>(words(SAME_FOOD.getOrDefault(String.join(" ", name), String.join(" ", name))));
        return catalog.stream()
                .filter(f -> wanted.equals(new LinkedHashSet<>(words(f.getName())))
                        || f.getNameLocal() != null && wanted.equals(new LinkedHashSet<>(words(f.getNameLocal()))))
                .findFirst().orElse(null);
    }

    private static List<String> similar(List<String> name, List<FoodCatalog> catalog) {
        record Near(String food, double share) {}
        return catalog.stream()
                .map(f -> {
                    List<String> w = words(f.getName());
                    return new Near(f.getName(), (double) w.stream().filter(name::contains).count() / w.size());
                })
                .filter(n -> n.share() > 0)
                .sorted(Comparator.comparingDouble(Near::share).reversed())
                .limit(3).map(Near::food).toList();
    }

    /** How many servings were eaten, or null when the amount can't be compared with the food's own serving. */
    private static BigDecimal servings(FoodCatalog food, BigDecimal amount, String unit) {
        if (amount == null) return BigDecimal.ONE;
        String own = food.getServingUnit() == null ? "" : String.join(" ", words(food.getServingUnit()));
        if (unit == null || unit.equals(own)) return amount.divide(servingSize(food), 4, RoundingMode.HALF_UP);
        return CONTAINERS.contains(unit) ? amount : null;
    }

    private static BigDecimal servingSize(FoodCatalog food) {
        String size = food.getServingSize() == null ? "" : food.getServingSize().trim();
        BigDecimal n = NUMBER.matcher(size).matches() ? number(size) : BigDecimal.ONE;
        return n.signum() > 0 ? n : BigDecimal.ONE;
    }

    private static MealItemDto item(FoodCatalog f, BigDecimal servings) {
        return MealItemDto.builder()
                .foodName(f.getName()).foodNameLocal(f.getNameLocal())
                .quantity(servings.multiply(servingSize(f)).setScale(1, RoundingMode.HALF_UP))
                .unit(f.getServingUnit() == null ? "serving" : f.getServingUnit())
                .calories(servings.multiply(BigDecimal.valueOf(f.getCaloriesPerServing())).setScale(0, RoundingMode.HALF_UP).intValue())
                .protein(times(f.getProteinPerServing(), servings)).carbs(times(f.getCarbsPerServing(), servings))
                .fat(times(f.getFatPerServing(), servings)).fiber(times(f.getFiberPerServing(), servings))
                .foodCatalogId(f.getId())
                .build();
    }

    private static BigDecimal times(BigDecimal perServing, BigDecimal servings) {
        return perServing == null ? null : perServing.multiply(servings).setScale(1, RoundingMode.HALF_UP);
    }
}
