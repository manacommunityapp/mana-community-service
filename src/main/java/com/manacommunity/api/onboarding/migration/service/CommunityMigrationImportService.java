package com.manacommunity.api.onboarding.migration.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.onboarding.migration.model.CommunityMigrationImportBatch;
import com.manacommunity.api.onboarding.migration.model.CommunityMigrationProject;
import com.manacommunity.api.onboarding.migration.model.MigrationProjectDtos.ImportBatchView;
import com.manacommunity.api.onboarding.migration.repository.CommunityMigrationImportBatchRepository;
import com.manacommunity.api.onboarding.migration.repository.CommunityMigrationProjectRepository;
import com.manacommunity.api.service.FieldEncryptionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

@Service
@RequiredArgsConstructor
public class CommunityMigrationImportService {
    private static final long MAX_FILE_BYTES = 5L * 1024 * 1024;
    private static final int MAX_REPORTED_ERRORS = 100;

    private final CommunityMigrationProjectRepository projectRepository;
    private final CommunityMigrationImportBatchRepository batchRepository;
    private final FieldEncryptionService encryptionService;
    private final ObjectMapper objectMapper;

    @Transactional
    public ImportBatchView stage(Long projectId, String moduleKey, MultipartFile file, Long actorId, Long scopedCommunityId) {
        CommunityMigrationProject project = findProject(projectId, scopedCommunityId);
        String module = moduleKey == null ? "" : moduleKey.trim().toUpperCase(Locale.ROOT);
        if (!project.getModules().contains(module)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Module is not included in this migration project");
        }
        if (!"PLANNING".equals(project.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Source files can only be staged while the project is in planning");
        }
        if (file == null || file.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a non-empty CSV file");
        if (file.getSize() > MAX_FILE_BYTES) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "CSV files must be 5 MiB or smaller");
        String filename = Optional.ofNullable(file.getOriginalFilename()).orElse("migration.csv");
        if (!filename.toLowerCase(Locale.ROOT).endsWith(".csv")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only CSV files are accepted");

        final String csv;
        try {
            byte[] bytes = file.getBytes();
            csv = new String(bytes, StandardCharsets.UTF_8);
            if (csv.indexOf('\u0000') >= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The uploaded file is not valid UTF-8 CSV text");
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Could not read the uploaded CSV file");
        }
        if (!encryptionService.isEnabled()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Secure migration staging is unavailable until field encryption is configured");
        }

        Validation result = validate(csv, module);
        CommunityMigrationImportBatch batch = CommunityMigrationImportBatch.builder()
                .projectId(projectId).moduleKey(module).fileName(safeFilename(filename)).sha256(sha256(csv))
                .encryptedCsv(encryptionService.encrypt(csv)).rowCount(result.rowCount).validRows(result.validRows)
                .errorRows(result.errorRows).duplicateRows(result.duplicateRows).debitTotal(result.debitTotal)
                .creditTotal(result.creditTotal).validationErrors(writeErrors(result.errors))
                .status(result.errorRows == 0 && result.duplicateRows == 0 ? "VALIDATED" : "EXCEPTION")
                .createdBy(actorId).build();
        return view(batchRepository.save(batch));
    }

    @Transactional(readOnly = true)
    public List<ImportBatchView> list(Long projectId, Long scopedCommunityId) {
        findProject(projectId, scopedCommunityId);
        return batchRepository.findByProjectIdOrderByCreatedAtDesc(projectId).stream().map(this::view).toList();
    }

    private CommunityMigrationProject findProject(Long id, Long scopedCommunityId) {
        CommunityMigrationProject project = projectRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Migration project not found"));
        if (scopedCommunityId != null && !scopedCommunityId.equals(project.getCommunity().getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Migration project is outside your community");
        }
        return project;
    }

    private Validation validate(String csv, String module) {
        List<List<String>> records;
        try { records = parseCsv(csv); }
        catch (IllegalArgumentException e) {
            return new Validation(0, 0, 1, 0, null, null, List.of("CSV structure is invalid: " + e.getMessage()));
        }
        if (records.isEmpty()) return new Validation(0, 0, 1, 0, null, null, List.of("CSV must contain a header row."));
        List<String> headers = records.get(0).stream().map(h -> h.trim().toLowerCase(Locale.ROOT)).toList();
        if (!headers.isEmpty() && headers.get(0).startsWith("\uFEFF")) {
            List<String> copy = new ArrayList<>(headers);
            copy.set(0, copy.get(0).substring(1));
            headers = copy;
        }
        Set<String> uniqueHeaders = new HashSet<>(headers);
        List<String> errors = new ArrayList<>();
        if (uniqueHeaders.size() != headers.size()) errors.add("Header row contains duplicate column names.");
        if (headers.stream().noneMatch(h -> h.equals("external_id") || h.equals("id"))) errors.add("Header row must include external_id or id.");
        if ("FINANCE".equals(module)) {
            for (String required : List.of("debit", "credit")) if (!headers.contains(required)) errors.add("FINANCE CSV is missing required column: " + required + ".");
        }
        if (!errors.isEmpty()) return new Validation(Math.max(0, records.size() - 1), 0,
                Math.max(1, records.size() - 1), 0, BigDecimal.ZERO, BigDecimal.ZERO, errors);

        int idIndex = headers.indexOf("external_id");
        if (idIndex < 0) idIndex = headers.indexOf("id");
        int debitIndex = headers.indexOf("debit");
        int creditIndex = headers.indexOf("credit");
        Set<String> ids = new HashSet<>();
        long valid = 0, errorsCount = 0, duplicateCount = 0;
        BigDecimal debits = BigDecimal.ZERO, credits = BigDecimal.ZERO;
        for (int i = 1; i < records.size(); i++) {
            List<String> row = records.get(i);
            if (row.size() == 1 && row.get(0).isBlank()) continue;
            List<String> rowIssues = new ArrayList<>();
            if (row.size() != headers.size()) rowIssues.add("column count does not match header");
            String externalId = idIndex < row.size() ? row.get(idIndex).trim() : "";
            if (externalId.isBlank()) rowIssues.add("external_id is required");
            else if (!ids.add(externalId)) { duplicateCount++; rowIssues.add("duplicate external_id"); }
            if ("FINANCE".equals(module) && row.size() > Math.max(debitIndex, creditIndex)) {
                try {
                    BigDecimal debit = number(row.get(debitIndex));
                    BigDecimal credit = number(row.get(creditIndex));
                    if (debit.signum() < 0 || credit.signum() < 0) rowIssues.add("debit and credit must be non-negative");
                    else { debits = debits.add(debit); credits = credits.add(credit); }
                } catch (NumberFormatException e) { rowIssues.add("debit and credit must be valid amounts"); }
            }
            if (rowIssues.isEmpty()) valid++;
            else {
                errorsCount++;
                if (errors.size() < MAX_REPORTED_ERRORS) errors.add("Row " + (i + 1) + ": " + String.join(", ", rowIssues) + ".");
            }
        }
        return new Validation(records.size() - 1L, valid, errorsCount, duplicateCount, debits, credits, errors);
    }

    private static List<List<String>> parseCsv(String input) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < input.length() && input.charAt(i + 1) == '"') { field.append('"'); i++; }
                else if (c == '"') quoted = false;
                else field.append(c);
            } else if (c == '"') {
                if (field.length() != 0) throw new IllegalArgumentException("unexpected quote");
                quoted = true;
            } else if (c == ',') { row.add(field.toString()); field.setLength(0); }
            else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < input.length() && input.charAt(i + 1) == '\n') i++;
                row.add(field.toString()); field.setLength(0);
                if (!(row.size() == 1 && row.get(0).isEmpty())) rows.add(row);
                row = new ArrayList<>();
            } else field.append(c);
        }
        if (quoted) throw new IllegalArgumentException("unclosed quoted value");
        if (field.length() > 0 || !row.isEmpty()) { row.add(field.toString()); rows.add(row); }
        return rows;
    }

    private ImportBatchView view(CommunityMigrationImportBatch batch) {
        List<String> errors;
        try { errors = objectMapper.readValue(batch.getValidationErrors(), new TypeReference<>() {}); }
        catch (Exception ignored) { errors = List.of("Validation report could not be read."); }
        return new ImportBatchView(batch.getId(), batch.getModuleKey(), batch.getFileName(), batch.getSha256(),
                batch.getRowCount(), batch.getValidRows(), batch.getErrorRows(), batch.getDuplicateRows(),
                batch.getDebitTotal(), batch.getCreditTotal(), errors, batch.getStatus(), batch.getCreatedBy(), batch.getCreatedAt());
    }

    private String writeErrors(List<String> errors) {
        try { return objectMapper.writeValueAsString(errors); }
        catch (Exception e) { return "[]"; }
    }

    private static BigDecimal number(String value) { return value == null || value.isBlank() ? BigDecimal.ZERO : new BigDecimal(value.trim()); }
    private static String safeFilename(String value) {
        String clean = value.replace('\\', '/');
        clean = clean.substring(clean.lastIndexOf('/') + 1).replaceAll("[^A-Za-z0-9._ -]", "_");
        return clean.length() > 180 ? clean.substring(clean.length() - 180) : clean;
    }
    private static String sha256(String content) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception e) { throw new IllegalStateException("SHA-256 is not available", e); }
    }

    private record Validation(long rowCount, long validRows, long errorRows, long duplicateRows,
                              BigDecimal debitTotal, BigDecimal creditTotal, List<String> errors) {}
}
