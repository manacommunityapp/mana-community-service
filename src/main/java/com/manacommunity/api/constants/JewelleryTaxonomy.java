package com.manacommunity.api.constants;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Standardized taxonomy and normalization helpers for Mana Jewellery Hub
 * separating product category, material composition, and craftsmanship style.
 */
public final class JewelleryTaxonomy {

    private JewelleryTaxonomy() {}

    public static final Map<String, String> CATEGORY_LABELS;
    public static final Map<String, String> MATERIAL_LABELS;
    public static final Map<String, String> STYLE_LABELS;

    private static final Map<String, String> CATEGORY_ALIASES;
    private static final Map<String, String> MATERIAL_ALIASES;
    private static final Map<String, String> STYLE_ALIASES;

    static {
        Map<String, String> cats = new LinkedHashMap<>();
        cats.put("NECKLACE", "Necklaces");
        cats.put("EARRINGS", "Earrings");
        cats.put("BANGLE", "Bangles");
        cats.put("RING", "Rings");
        cats.put("BRACELET", "Bracelets");
        cats.put("CHAIN", "Chains");
        cats.put("PENDANT", "Pendants");
        cats.put("LOCKET", "Lockets");
        cats.put("MAANG_TIKKA", "Maang Tikas");
        cats.put("HIP_BELT", "Hip Belts");
        cats.put("ANKLET", "Anklets");
        cats.put("NOSE_RING", "Nose Rings");
        cats.put("OTHER", "Other");
        CATEGORY_LABELS = Collections.unmodifiableMap(cats);

        Map<String, String> catAlias = new LinkedHashMap<>();
        catAlias.put("NECKLACES", "NECKLACE");
        catAlias.put("EARRING", "EARRINGS");
        catAlias.put("BANGLES", "BANGLE");
        catAlias.put("RINGS", "RING");
        catAlias.put("BRACELETS", "BRACELET");
        catAlias.put("CHAINS", "CHAIN");
        catAlias.put("PENDANTS", "PENDANT");
        catAlias.put("LOCKETS", "LOCKET");
        catAlias.put("MAANG_TIKAS", "MAANG_TIKKA");
        catAlias.put("MAANG_TIKA", "MAANG_TIKKA");
        catAlias.put("HIP_BELTS", "HIP_BELT");
        catAlias.put("ANKLETS", "ANKLET");
        catAlias.put("NOSE_RINGS", "NOSE_RING");
        CATEGORY_ALIASES = Collections.unmodifiableMap(catAlias);

        Map<String, String> mats = new LinkedHashMap<>();
        mats.put("GOLD", "Gold");
        mats.put("SILVER", "Silver");
        mats.put("DIAMOND", "Diamond");
        mats.put("PLATINUM", "Platinum");
        mats.put("PANCHALOHA", "Panchaloha");
        mats.put("GOLD_PLATED", "Gold Plated");
        mats.put("GERMAN_SILVER", "German Silver");
        mats.put("GEMSTONE", "Gemstone");
        mats.put("IMITATION", "Imitation Jewellery");
        mats.put("ARTIFICIAL", "Fashion / Artificial");
        MATERIAL_LABELS = Collections.unmodifiableMap(mats);

        Map<String, String> matAlias = new LinkedHashMap<>();
        matAlias.put("PANCHALOHAM", "PANCHALOHA");
        matAlias.put("GOLDPLATED", "GOLD_PLATED");
        matAlias.put("GERMANSILVER", "GERMAN_SILVER");
        matAlias.put("IMITATION_JEWELLERY", "IMITATION");
        MATERIAL_ALIASES = Collections.unmodifiableMap(matAlias);

        Map<String, String> styles = new LinkedHashMap<>();
        styles.put("ANTIQUE", "Antique");
        styles.put("NAKSHI", "Nakshi");
        styles.put("TEMPLE", "Temple");
        styles.put("VICTORIAN", "Victorian");
        styles.put("FULL_STONE", "Full Stone");
        styles.put("KUNDAN_POLKI", "Kundan & Polki");
        styles.put("BRIDAL", "Bridal");
        styles.put("DAILY_WEAR", "Daily Wear");
        styles.put("MINIMALIST", "Minimalist");
        STYLE_LABELS = Collections.unmodifiableMap(styles);

        Map<String, String> styleAlias = new LinkedHashMap<>();
        styleAlias.put("KUNDAN", "KUNDAN_POLKI");
        styleAlias.put("POLKI", "KUNDAN_POLKI");
        styleAlias.put("DAILY", "DAILY_WEAR");
        STYLE_ALIASES = Collections.unmodifiableMap(styleAlias);
    }

    private static String sanitizeKey(String raw) {
        return raw.trim()
                .toUpperCase()
                .replace('-', '_')
                .replace(' ', '_');
    }

    public static String normalizeCategory(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Jewellery category must not be blank");
        }
        String key = sanitizeKey(raw);
        String canonical = CATEGORY_ALIASES.getOrDefault(key, key);
        if (!CATEGORY_LABELS.containsKey(canonical)) {
            throw new IllegalArgumentException("Invalid jewellery category: " + raw);
        }
        return canonical;
    }

    public static String normalizeMaterial(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Jewellery material must not be blank");
        }
        String key = sanitizeKey(raw);
        String canonical = MATERIAL_ALIASES.getOrDefault(key, key);
        if (!MATERIAL_LABELS.containsKey(canonical)) {
            throw new IllegalArgumentException("Invalid jewellery material: " + raw);
        }
        return canonical;
    }

    public static String normalizeStyleOptional(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String key = sanitizeKey(raw);
        String canonical = STYLE_ALIASES.getOrDefault(key, key);
        if (!STYLE_LABELS.containsKey(canonical)) {
            throw new IllegalArgumentException("Invalid jewellery style: " + raw);
        }
        return canonical;
    }

    public static String categoryLabel(String id) {
        return CATEGORY_LABELS.getOrDefault(id, id);
    }

    public static String materialLabel(String id) {
        return MATERIAL_LABELS.getOrDefault(id, id);
    }

    public static String styleLabel(String id) {
        return STYLE_LABELS.getOrDefault(id, id);
    }
}
