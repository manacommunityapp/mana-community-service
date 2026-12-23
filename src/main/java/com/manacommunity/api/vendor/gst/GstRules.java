package com.manacommunity.api.vendor.gst;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** GST arithmetic and checks used on vendor invoices (Indian GST, 2017 onwards). */
public final class GstRules {
    private GstRules() {}

    public static final Set<BigDecimal> RATES = Set.of(
            new BigDecimal("0"), new BigDecimal("0.25"), new BigDecimal("3"), new BigDecimal("5"),
            new BigDecimal("12"), new BigDecimal("18"), new BigDecimal("28"));

    private static final Pattern GSTIN = Pattern.compile("^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]$");
    private static final String CHARS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ";

    /** State and union territory codes as used in GSTINs and place of supply. */
    public static final Map<String, String> STATES = Map.ofEntries(
            Map.entry("01", "Jammu and Kashmir"), Map.entry("02", "Himachal Pradesh"), Map.entry("03", "Punjab"),
            Map.entry("04", "Chandigarh"), Map.entry("05", "Uttarakhand"), Map.entry("06", "Haryana"),
            Map.entry("07", "Delhi"), Map.entry("08", "Rajasthan"), Map.entry("09", "Uttar Pradesh"),
            Map.entry("10", "Bihar"), Map.entry("11", "Sikkim"), Map.entry("12", "Arunachal Pradesh"),
            Map.entry("13", "Nagaland"), Map.entry("14", "Manipur"), Map.entry("15", "Mizoram"),
            Map.entry("16", "Tripura"), Map.entry("17", "Meghalaya"), Map.entry("18", "Assam"),
            Map.entry("19", "West Bengal"), Map.entry("20", "Jharkhand"), Map.entry("21", "Odisha"),
            Map.entry("22", "Chhattisgarh"), Map.entry("23", "Madhya Pradesh"), Map.entry("24", "Gujarat"),
            Map.entry("26", "Dadra and Nagar Haveli and Daman and Diu"), Map.entry("27", "Maharashtra"),
            Map.entry("29", "Karnataka"), Map.entry("30", "Goa"), Map.entry("31", "Lakshadweep"),
            Map.entry("32", "Kerala"), Map.entry("33", "Tamil Nadu"), Map.entry("34", "Puducherry"),
            Map.entry("35", "Andaman and Nicobar Islands"), Map.entry("36", "Telangana"),
            Map.entry("37", "Andhra Pradesh"), Map.entry("38", "Ladakh"), Map.entry("97", "Other Territory"));

    /** Format and check digit (the 15th character), as published by GSTN. */
    public static boolean validGstin(String gstin) {
        if (gstin == null) return false;
        String g = gstin.trim().toUpperCase();
        if (!GSTIN.matcher(g).matches() || !STATES.containsKey(g.substring(0, 2))) return false;
        int sum = 0;
        for (int i = 0; i < 14; i++) {
            int v = CHARS.indexOf(g.charAt(i)) * (i % 2 == 0 ? 1 : 2);
            sum += v / 36 + v % 36;
        }
        int check = (36 - sum % 36) % 36;
        return g.charAt(14) == CHARS.charAt(check);
    }

    public static boolean validHsn(String code) {
        return code == null || code.isBlank() || code.trim().matches("^[0-9]{4}$|^[0-9]{6}$|^[0-9]{8}$");
    }

    /** "26-27" for 1 Apr 2026 to 31 Mar 2027. */
    public static String financialYear(LocalDate d) {
        int start = d.getMonthValue() >= 4 ? d.getYear() : d.getYear() - 1;
        return String.format("%02d-%02d", start % 100, (start + 1) % 100);
    }

    public static BigDecimal money(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }

    /** Amount in words, Indian system (lakh, crore), e.g. "Rupees One Lakh Twenty Thousand Only". */
    public static String inWords(BigDecimal amount) {
        BigDecimal a = money(amount);
        long rupees = a.longValue();
        int paise = a.remainder(BigDecimal.ONE).movePointRight(2).intValue();
        String words = rupees == 0 ? "Zero" : words(rupees);
        return "Rupees " + words + (paise > 0 ? " and " + words(paise) + " Paise" : "") + " Only";
    }

    private static final String[] ONES = {"", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine", "Ten",
            "Eleven", "Twelve", "Thirteen", "Fourteen", "Fifteen", "Sixteen", "Seventeen", "Eighteen", "Nineteen"};
    private static final String[] TENS = {"", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety"};

    private static String below100(int n) {
        return n < 20 ? ONES[n] : (TENS[n / 10] + (n % 10 > 0 ? " " + ONES[n % 10] : ""));
    }

    private static String below1000(int n) {
        String s = n >= 100 ? ONES[n / 100] + " Hundred" : "";
        int r = n % 100;
        return r == 0 ? s : (s.isEmpty() ? below100(r) : s + " " + below100(r));
    }

    static String words(long n) {
        StringBuilder sb = new StringBuilder();
        long crore = n / 10_000_000; n %= 10_000_000;
        long lakh = n / 100_000; n %= 100_000;
        long thousand = n / 1000; n %= 1000;
        if (crore > 0) sb.append(words(crore)).append(" Crore ");
        if (lakh > 0) sb.append(below100((int) lakh)).append(" Lakh ");
        if (thousand > 0) sb.append(below100((int) thousand)).append(" Thousand ");
        if (n > 0) sb.append(below1000((int) n));
        return sb.toString().trim();
    }
}
