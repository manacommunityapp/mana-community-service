package com.manacommunity.api.sports.util;

import com.manacommunity.api.exception.InvalidInputException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cricket overs and balls conversion utilities.
 * Converts cricket notation (e.g., {@code "19.5"} = 19 overs + 5 balls = 119 balls)
 * to true fractional overs ({@code 119 / 6 = 19.8333...}) so Net Run Rate and
 * economy rates never use base-10 decimal math on 6-ball overs.
 */
public final class CricketOversUtils {

    private static final int BALLS_PER_OVER = 6;
    private static final Pattern SCORE_OVERS_PATTERN = Pattern.compile("\\((\\d+(?:\\.\\d+)?)\\s*ov\\)", Pattern.CASE_INSENSITIVE);

    private CricketOversUtils() {}

    /**
     * Converts cricket overs notation ({@code "19.5"}) to total legal balls ({@code 119}).
     */
    public static int oversNotationToBalls(String oversStr) {
        if (oversStr == null || oversStr.isBlank()) {
            return 0;
        }
        String trimmed = oversStr.trim();
        String[] parts = trimmed.split("\\.");
        if (parts.length > 2) {
            throw new InvalidInputException("Invalid cricket overs notation: " + oversStr);
        }
        int completedOvers;
        int ballsInOver = 0;
        try {
            completedOvers = Integer.parseInt(parts[0]);
            if (parts.length == 2 && !parts[1].isEmpty()) {
                ballsInOver = Integer.parseInt(parts[1]);
            }
        } catch (NumberFormatException ex) {
            throw new InvalidInputException("Invalid cricket overs notation: " + oversStr);
        }
        if (completedOvers < 0 || ballsInOver < 0 || ballsInOver >= BALLS_PER_OVER) {
            throw new InvalidInputException("Invalid cricket overs notation (balls must be 0-5): " + oversStr);
        }
        return completedOvers * BALLS_PER_OVER + ballsInOver;
    }

    /**
     * Converts a persisted {@link BigDecimal} overs notation value (e.g. {@code 3.5}) to balls.
     */
    public static int bigDecimalNotationToBalls(BigDecimal oversNotation) {
        if (oversNotation == null || oversNotation.compareTo(BigDecimal.ZERO) <= 0) {
            return 0;
        }
        return oversNotationToBalls(oversNotation.stripTrailingZeros().toPlainString());
    }

    /**
     * Converts cricket overs notation ({@code "19.5"}) to true fractional overs ({@code 19.8333}).
     */
    public static BigDecimal oversNotationToTrueOvers(String oversStr, int scale) {
        int balls = oversNotationToBalls(oversStr);
        if (balls <= 0) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(balls).divide(BigDecimal.valueOf(BALLS_PER_OVER), scale, RoundingMode.HALF_UP);
    }

    /**
     * Converts total balls ({@code 119}) back to cricket notation ({@code "19.5"}).
     */
    public static String ballsToOversNotation(int totalBalls) {
        if (totalBalls <= 0) {
            return "0.0";
        }
        return (totalBalls / BALLS_PER_OVER) + "." + (totalBalls % BALLS_PER_OVER);
    }

    /**
     * Extracts cricket overs from formatted score strings like {@code "142/5 (19.5 ov)"}.
     */
    public static String extractOversFromScore(String scoreFormatted) {
        if (scoreFormatted == null || scoreFormatted.isBlank()) {
            return null;
        }
        Matcher m = SCORE_OVERS_PATTERN.matcher(scoreFormatted);
        return m.find() ? m.group(1) : null;
    }

    /**
     * Resolves exact legal balls from explicit string notation, formatted score text, or legacy integer overs.
     */
    public static int resolveBalls(String explicitOversStr, String formattedScore, Integer legacyWholeOvers) {
        if (explicitOversStr != null && !explicitOversStr.isBlank()) {
            return oversNotationToBalls(explicitOversStr);
        }
        String fromScore = extractOversFromScore(formattedScore);
        if (fromScore != null) {
            return oversNotationToBalls(fromScore);
        }
        if (legacyWholeOvers != null && legacyWholeOvers > 0) {
            return legacyWholeOvers * BALLS_PER_OVER;
        }
        return 0;
    }
}
