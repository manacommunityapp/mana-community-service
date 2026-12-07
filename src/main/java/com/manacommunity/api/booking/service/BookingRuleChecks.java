package com.manacommunity.api.booking.service;

import com.manacommunity.api.booking.entity.BusinessRule;
import com.manacommunity.api.booking.entity.enums.RuleType;
import com.manacommunity.api.user.model.AppUser;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Period;
import java.util.List;

/**
 * The booking rules an amenity can set about who may book and when: members only, guests, age, gender and
 * the hours the booking may fall in. Rules with a value that cannot be read are ignored rather than blocking everyone.
 */
final class BookingRuleChecks {

    private BookingRuleChecks() {
    }

    static void check(List<BusinessRule> rules, AppUser user, LocalTime start, LocalTime end, Integer guests, LocalDate today) {
        check(rules, user, start, end, guests, today, null);
    }

    static void check(List<BusinessRule> rules, AppUser user, LocalTime start, LocalTime end, Integer guests, LocalDate today,
                      LocalDate bookingDate) {
        for (BusinessRule rule : rules) {
            if (rule.getRuleType() == null) continue;
            String value = rule.getRuleValue() == null ? "" : rule.getRuleValue().trim();
            switch (rule.getRuleType()) {
                case MEMBERS_ONLY -> {
                    if (user.getFlatNo() == null || user.getFlatNo().isBlank()) {
                        throw refused(rule, "This amenity is for residents with a flat in the society");
                    }
                }
                case GUESTS_ALLOWED -> {
                    int most = value.equalsIgnoreCase("false") || value.equals("0") ? 0 : integer(value, Integer.MAX_VALUE);
                    int asked = guests == null ? 0 : guests;
                    if (asked > most) {
                        throw refused(rule, most == 0 ? "Guests are not allowed here" : "At most " + most + " guests are allowed here");
                    }
                }
                case TIME_RESTRICTION -> {
                    LocalTime[] window = window(value);
                    if (window != null && (start.isBefore(window[0]) || end.isAfter(window[1]))) {
                        throw refused(rule, "Bookings here must fall between " + window[0] + " and " + window[1]);
                    }
                }
                case AGE_RESTRICTION -> {
                    int limit = integer(value, -1);
                    if (limit >= 0) {
                        if (user.getDateOfBirth() == null) {
                            throw refused(rule, "Add your date of birth to your profile to book this amenity");
                        }
                        int age = Period.between(user.getDateOfBirth(), today).getYears();
                        boolean maximum = "<=".equals(rule.getRuleOperator()) || "<".equals(rule.getRuleOperator());
                        if (maximum ? age > limit : age < limit) {
                            throw refused(rule, maximum ? "This amenity is for ages up to " + limit : "This amenity is for ages " + limit + " and over");
                        }
                    }
                }
                case GENDER_RESTRICTION -> {
                    if (!value.isEmpty() && !value.equalsIgnoreCase(user.getGender() == null ? "" : user.getGender().trim())) {
                        throw refused(rule, "This amenity is reserved for " + value.toLowerCase() + " residents");
                    }
                }
                case WEEKDAY_RULE, WEEKEND_RULE -> {
                    if (bookingDate != null) {
                        boolean weekend = bookingDate.getDayOfWeek() == java.time.DayOfWeek.SATURDAY
                                || bookingDate.getDayOfWeek() == java.time.DayOfWeek.SUNDAY;
                        boolean forWeekends = rule.getRuleType() == RuleType.WEEKEND_RULE;
                        if (weekend == forWeekends) {
                            dayLimit(rule, value, start, end, forWeekends ? "weekends" : "weekdays");
                        }
                    }
                }
                default -> {
                    // quota and approval rules are handled elsewhere
                }
            }
        }
    }

    /** "closed" shuts the amenity on those days; a number caps one booking to that many hours. */
    private static void dayLimit(BusinessRule rule, String value, LocalTime start, LocalTime end, String days) {
        if (value.equalsIgnoreCase("closed") || value.equals("0") || value.equalsIgnoreCase("false")) {
            throw refused(rule, "This amenity is closed on " + days);
        }
        double hours = decimal(value);
        if (hours > 0 && java.time.Duration.between(start, end).toMinutes() > hours * 60) {
            throw refused(rule, "Bookings on " + days + " are limited to " + (hours == Math.floor(hours) ? String.valueOf((int) hours) : String.valueOf(hours)) + " hours");
        }
    }

    private static double decimal(String value) {
        try {
            return Double.parseDouble(value.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static IllegalStateException refused(BusinessRule rule, String fallback) {
        String why = rule.getDescription() != null && !rule.getDescription().isBlank() ? rule.getDescription().trim() : fallback;
        return new IllegalStateException(why);
    }

    private static int integer(String value, int otherwise) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return otherwise;
        }
    }

    /** Reads "06:00-22:00". */
    static LocalTime[] window(String value) {
        String[] parts = value.split("-");
        if (parts.length != 2) return null;
        try {
            return new LocalTime[]{LocalTime.parse(parts[0].trim()), LocalTime.parse(parts[1].trim())};
        } catch (RuntimeException e) {
            return null;
        }
    }
}
