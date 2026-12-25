package com.manacommunity.api.health.intelligence.service;

import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import com.manacommunity.api.health.intelligence.dto.HealthIntelligenceDtos.ExtractedMeasurementDto;
import com.manacommunity.api.health.intelligence.entity.BiomarkerDefinition;
import org.apache.tika.Tika;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic laboratory report text, CSV, and PDF parser.
 * Never fabricates measurements: unrecognized or unit-missing values are flagged for resident verification.
 */
@Component
public class ReportParserEngine {

    private static final Tika TIKA = new Tika();
    private static final Pattern NUMBER_PATTERN = Pattern.compile("(-?\\d+(?:\\.\\d+)?)");
    private static final Pattern RANGE_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*[-–to]+\\s*(\\d+(?:\\.\\d+)?)");
    private static final Pattern UNIT_PATTERN = Pattern.compile(
            "(%|mg/dL|g/dL|ng/mL|pg/mL|uIU/mL|mIU/L|IU/L|U/L|mmol/L|umol/L|10\\^3/uL|10\\^6/uL|mg/L|cells/uL|K/uL)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ISO_DATE_PATTERN = Pattern.compile("\\b(20\\d{2}-\\d{2}-\\d{2})\\b");
    private static final Pattern DMY_DATE_PATTERN = Pattern.compile("\\b(\\d{2}[/-]\\d{2}[/-]20\\d{2})\\b");

    public record ParsedReport(
            String extractedText,
            String detectedMimeType,
            String detectedLabName,
            LocalDate detectedReportDate,
            List<ExtractedMeasurementDto> measurements,
            List<String> warnings
    ) {}

    public ParsedReport parseBytes(byte[] bytes, String filename, List<BiomarkerDefinition> catalog) {
        if (bytes == null || bytes.length == 0) {
            throw new IllegalArgumentException("Uploaded file is empty.");
        }
        String detectedMime = TIKA.detect(bytes, filename != null ? filename : "report");
        String text;
        List<String> warnings = new ArrayList<>();

        boolean looksPdf = (detectedMime != null && detectedMime.toLowerCase(Locale.ROOT).contains("pdf"))
                || (filename != null && filename.toLowerCase(Locale.ROOT).endsWith(".pdf"));

        if (looksPdf) {
            text = extractTextFromPdf(bytes, warnings);
        } else if (detectedMime != null && detectedMime.startsWith("image/")) {
            text = "";
            warnings.add("Image uploaded. Optical character recognition is not enabled on this server; review or enter measurements manually before confirming.");
        } else {
            text = new String(bytes, StandardCharsets.UTF_8);
        }

        ParsedReport textParsed = parseText(text, catalog);
        warnings.addAll(textParsed.warnings());
        return new ParsedReport(
                text,
                detectedMime,
                textParsed.detectedLabName(),
                textParsed.detectedReportDate(),
                textParsed.measurements(),
                warnings
        );
    }

    public ParsedReport parseText(String rawText, List<BiomarkerDefinition> catalog) {
        List<String> warnings = new ArrayList<>();
        if (rawText == null || rawText.isBlank()) {
            warnings.add("No readable text found in report. Add measurements manually or verify scanned values.");
            return new ParsedReport("", "text/plain", null, null, List.of(), warnings);
        }

        String detectedLabName = detectLabName(rawText);
        LocalDate detectedDate = detectReportDate(rawText);
        List<ExtractedMeasurementDto> results = new ArrayList<>();
        Set<String> seenLines = new HashSet<>();

        String[] lines = rawText.split("\\r?\\n");
        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#") || !seenLines.add(line)) {
                continue;
            }
            // Skip CSV header rows
            String lower = line.toLowerCase(Locale.ROOT);
            if ((lower.contains("biomarker") || lower.contains("test name")) && lower.contains("value")) {
                continue;
            }

            ExtractedMeasurementDto item = line.contains(",")
                    ? parseCsvLine(line, catalog)
                    : parseFreeTextLine(line, catalog);
            if (item != null) {
                results.add(item);
            }
        }

        if (results.isEmpty()) {
            warnings.add("No structured biomarker measurements could be matched automatically. You can add rows manually before confirming.");
        }
        return new ParsedReport(rawText, "text/plain", detectedLabName, detectedDate, results, warnings);
    }

    private String extractTextFromPdf(byte[] bytes, List<String> warnings) {
        try (PdfReader reader = new PdfReader(new ByteArrayInputStream(bytes))) {
            PdfTextExtractor extractor = new PdfTextExtractor(reader);
            StringBuilder sb = new StringBuilder();
            int pages = reader.getNumberOfPages();
            for (int i = 1; i <= pages; i++) {
                String pageText = extractor.getTextFromPage(i);
                if (pageText != null && !pageText.isBlank()) {
                    sb.append(pageText).append('\n');
                }
            }
            String out = sb.toString().trim();
            if (out.isEmpty()) {
                warnings.add("PDF contains no embedded text layer (likely a scanned image). Please verify or enter values manually.");
            }
            return out;
        } catch (Exception e) {
            warnings.add("Could not extract PDF text layer automatically (" + e.getMessage() + "). Enter values manually to verify.");
            return "";
        }
    }

    private ExtractedMeasurementDto parseCsvLine(String line, List<BiomarkerDefinition> catalog) {
        String[] parts = line.split(",");
        if (parts.length < 2) {
            return parseFreeTextLine(line, catalog);
        }
        String label = parts[0].trim().replaceAll("^\"|\"$", "");
        String valToken = parts[1].trim().replaceAll("^\"|\"$", "");
        BigDecimal value = parseFirstNumber(valToken);
        if (label.isEmpty() || value == null) {
            return parseFreeTextLine(line, catalog);
        }

        BiomarkerDefinition matched = matchCatalog(label, catalog);
        String unit = parts.length >= 3 ? parts[2].trim().replaceAll("^\"|\"$", "") : "";
        if (unit.isEmpty()) {
            unit = matched != null ? matched.getDefaultUnit() : "";
        }
        String refText = parts.length >= 4 ? parts[3].trim().replaceAll("^\"|\"$", "") : null;
        BigDecimal[] refBounds = parseRange(refText != null ? refText : line);

        boolean uncertain = matched == null || unit.isEmpty();
        return ExtractedMeasurementDto.builder()
                .biomarkerCode(matched != null ? matched.getCode() : toCode(label))
                .biomarkerName(matched != null ? matched.getName() : label)
                .category(matched != null ? matched.getCategory() : "OTHER")
                .numericValue(value)
                .unit(unit.isEmpty() ? "unit" : unit)
                .labReferenceLow(refBounds[0])
                .labReferenceHigh(refBounds[1])
                .labReferenceText(refText)
                .statusFlag(computeStatus(value, refBounds[0], refBounds[1]))
                .confidence(uncertain ? "LOW" : "HIGH")
                .needsVerification(uncertain)
                .rawLine(line)
                .build();
    }

    private ExtractedMeasurementDto parseFreeTextLine(String line, List<BiomarkerDefinition> catalog) {
        BiomarkerDefinition matched = matchCatalog(line, catalog);
        if (matched == null) {
            return null;
        }
        // Look for the first number AFTER the matched keyword or anywhere after a colon/tab/space
        String remainder = stripMatchedLabel(line, matched);
        BigDecimal value = parseFirstNumber(remainder);
        if (value == null) {
            return null;
        }

        Matcher unitMatcher = UNIT_PATTERN.matcher(remainder);
        String unit = unitMatcher.find() ? unitMatcher.group(1) : matched.getDefaultUnit();
        boolean unitExplicit = remainder.toLowerCase(Locale.ROOT).contains(unit.toLowerCase(Locale.ROOT));

        BigDecimal[] refBounds = parseRange(remainder);
        String refText = (refBounds[0] != null && refBounds[1] != null)
                ? refBounds[0].stripTrailingZeros().toPlainString() + " - " + refBounds[1].stripTrailingZeros().toPlainString()
                : null;

        boolean uncertain = !unitExplicit;
        return ExtractedMeasurementDto.builder()
                .biomarkerCode(matched.getCode())
                .biomarkerName(matched.getName())
                .category(matched.getCategory())
                .numericValue(value)
                .unit(unit)
                .labReferenceLow(refBounds[0])
                .labReferenceHigh(refBounds[1])
                .labReferenceText(refText)
                .statusFlag(computeStatus(value, refBounds[0], refBounds[1]))
                .confidence(uncertain ? "MEDIUM" : "HIGH")
                .needsVerification(true)
                .rawLine(line)
                .build();
    }

    public static BiomarkerDefinition matchCatalog(String text, List<BiomarkerDefinition> catalog) {
        String lower = text.toLowerCase(Locale.ROOT);
        for (BiomarkerDefinition def : catalog) {
            if (lower.equals(def.getCode().toLowerCase(Locale.ROOT))
                    || lower.contains(def.getName().toLowerCase(Locale.ROOT))
                    || lower.contains(def.getCode().toLowerCase(Locale.ROOT).replace('_', ' '))) {
                return def;
            }
            if (def.getAliases() != null && !def.getAliases().isBlank()) {
                for (String alias : def.getAliases().split(",")) {
                    String a = alias.trim().toLowerCase(Locale.ROOT);
                    if (!a.isEmpty() && containsToken(lower, a)) {
                        return def;
                    }
                }
            }
        }
        return null;
    }

    private static boolean containsToken(String text, String token) {
        Pattern p = Pattern.compile("(?<![a-z0-9])" + Pattern.quote(token) + "(?![a-z0-9])", Pattern.CASE_INSENSITIVE);
        return p.matcher(text).find();
    }

    private static String stripMatchedLabel(String line, BiomarkerDefinition def) {
        String lower = line.toLowerCase(Locale.ROOT);
        List<String> candidates = new ArrayList<>();
        candidates.add(def.getName().toLowerCase(Locale.ROOT));
        candidates.add(def.getCode().toLowerCase(Locale.ROOT).replace('_', ' '));
        if (def.getAliases() != null) {
            for (String a : def.getAliases().split(",")) {
                if (!a.isBlank()) candidates.add(a.trim().toLowerCase(Locale.ROOT));
            }
        }
        candidates.sort(Comparator.comparingInt(String::length).reversed());
        for (String c : candidates) {
            int idx = lower.indexOf(c);
            if (idx >= 0) {
                return line.substring(idx + c.length());
            }
        }
        return line;
    }

    private static BigDecimal parseFirstNumber(String text) {
        if (text == null) return null;
        Matcher m = NUMBER_PATTERN.matcher(text);
        if (m.find()) {
            try {
                return new BigDecimal(m.group(1));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static BigDecimal[] parseRange(String text) {
        if (text == null) return new BigDecimal[]{null, null};
        Matcher m = RANGE_PATTERN.matcher(text);
        if (m.find()) {
            try {
                BigDecimal lo = new BigDecimal(m.group(1));
                BigDecimal hi = new BigDecimal(m.group(2));
                if (hi.compareTo(lo) >= 0) {
                    return new BigDecimal[]{lo, hi};
                }
            } catch (NumberFormatException ignored) {
                // fall through
            }
        }
        return new BigDecimal[]{null, null};
    }

    public static String computeStatus(BigDecimal value, BigDecimal low, BigDecimal high) {
        if (value == null || (low == null && high == null)) {
            return "UNSPECIFIED";
        }
        if (low != null && value.compareTo(low) < 0) {
            return "LOW";
        }
        if (high != null && value.compareTo(high) > 0) {
            return "HIGH";
        }
        return "NORMAL";
    }

    private static String detectLabName(String text) {
        for (String line : text.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;
            if (trimmed.toLowerCase(Locale.ROOT).matches(".*\\b(diagnostics|diagnostic|laboratory|lab|pathology|hospital|medical center|clinic)\\b.*")
                    && trimmed.length() <= 140) {
                return trimmed;
            }
        }
        return null;
    }

    private static LocalDate detectReportDate(String text) {
        Matcher iso = ISO_DATE_PATTERN.matcher(text);
        if (iso.find()) {
            try {
                return LocalDate.parse(iso.group(1));
            } catch (Exception ignored) {
                // ignore
            }
        }
        Matcher dmy = DMY_DATE_PATTERN.matcher(text);
        if (dmy.find()) {
            String raw = dmy.group(1).replace('/', '-');
            try {
                return LocalDate.parse(raw, DateTimeFormatter.ofPattern("dd-MM-yyyy"));
            } catch (Exception ignored) {
                // ignore
            }
        }
        return null;
    }

    public static String toCode(String name) {
        String clean = name.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", "_").replaceAll("^_+|_+$", "");
        return clean.isEmpty() ? "CUSTOM_MARKER" : (clean.length() > 64 ? clean.substring(0, 64) : clean);
    }
}
