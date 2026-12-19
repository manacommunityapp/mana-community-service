package com.manacommunity.api.sports.engine;

import com.manacommunity.api.exception.InvalidInputException;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class ScoringEngineRegistry {

    private static final Set<String> SUPPORTED_CONFIGURABLE_SPORTS = Set.of(
            "CRICKET", "CRICKET_TENNIS_BALL", "BOX_CRICKET", "GULLY_CRICKET",
            "BADMINTON", "VOLLEYBALL", "BEACH_VOLLEYBALL", "GRASS_VOLLEYBALL", "THROWBALL",
            "TABLE_TENNIS", "TENNIS",
            "PICKLEBALL", "SQUASH", "CARROM", "FOOSBALL",
            "POOL", "BILLIARDS", "SNOOKER", "DART", "BOWLING", "TUG_OF_WAR", "CHESS",
            "FOOTBALL", "SOCCER", "BASKETBALL", "KABADDI", "DEFAULT", "GENERIC", "CUSTOM"
    );

    private final Map<String, ScoringEngine> engines = new ConcurrentHashMap<>();
    private final DefaultScoringEngine defaultEngine;

    public ScoringEngineRegistry(List<ScoringEngine> engineList, DefaultScoringEngine defaultEngine) {
        this.defaultEngine = defaultEngine;
        for (ScoringEngine engine : engineList) {
            engine.getSportTypes().forEach(type -> engines.put(type.toUpperCase(Locale.ROOT), engine));
        }
    }

    public ScoringEngine getEngine(String sportType) {
        if (sportType == null || sportType.isBlank()) return defaultEngine;
        return engines.getOrDefault(normalize(sportType), defaultEngine);
    }

    /**
     * Strict engine lookup that refuses to silently run an unsupported sport
     * through {@link DefaultScoringEngine}.
     */
    public ScoringEngine getRequiredEngine(String sportType) {
        if (sportType == null || sportType.isBlank()) {
            throw new InvalidInputException("Sport type is required for scoring engine resolution.");
        }
        String normalized = normalize(sportType);
        if (engines.containsKey(normalized)) {
            return engines.get(normalized);
        }
        if (SUPPORTED_CONFIGURABLE_SPORTS.contains(normalized)) {
            return defaultEngine;
        }
        throw new InvalidInputException("Unsupported sport scoring engine: " + sportType);
    }

    private static String normalize(String sportType) {
        return sportType.trim()
                .toUpperCase(Locale.ROOT)
                .replaceAll("[()]+", "")
                .replaceAll("[\\s-]+", "_")
                .replaceAll("_+", "_")
                .replaceAll("^_|_$", "");
    }
}
