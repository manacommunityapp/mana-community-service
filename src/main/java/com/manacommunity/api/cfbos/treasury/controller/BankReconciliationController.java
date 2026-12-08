package com.manacommunity.api.cfbos.treasury.controller;

import com.manacommunity.api.cfbos.treasury.dto.BankStatementUploadResponse;
import com.manacommunity.api.cfbos.treasury.entity.BankStatementTransaction;
import com.manacommunity.api.cfbos.treasury.service.BankStatementReconciliationService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;

@RestController
@RequestMapping("/api/finance/treasury/reconciliation")
@RequiredArgsConstructor
public class BankReconciliationController {

    private final BankStatementReconciliationService reconciliationService;
    private final LoggedInUserService loggedInUserService;
    private final com.manacommunity.api.cfbos.treasury.parser.CsvBankStatementParser csvParser;
    private final com.manacommunity.api.cfbos.treasury.repository.BankStatementMappingRepository mappings;

    @PostMapping("/upload")
    @PreAuthorize("hasAuthority('Manage Treasury') or hasAuthority('Admin')")
    public ResponseEntity<BankStatementUploadResponse> uploadStatement(
            @RequestParam("file") MultipartFile file,
            @AuthenticationPrincipal UserPrincipal principal) throws Exception {
        AppUser user = loggedInUserService.resolve(principal);
        String content = new String(file.getBytes(), StandardCharsets.UTF_8);
        String filename = file.getOriginalFilename() != null ? file.getOriginalFilename() : "statement.txt";
        return ResponseEntity.ok(reconciliationService.processStatement(content, filename, user.getCommunity()));
    }

    /** The header row and first rows of a bank's CSV, so the office can say which column is which. */
    @PostMapping("/csv/preview")
    @PreAuthorize("hasAuthority('Manage Treasury') or hasAuthority('Admin')")
    public ResponseEntity<com.manacommunity.api.cfbos.treasury.parser.CsvBankStatementParser.Preview> previewCsv(
            @RequestParam("file") MultipartFile file) throws Exception {
        return ResponseEntity.ok(csvParser.preview(new String(file.getBytes(), StandardCharsets.UTF_8)));
    }

    /** Imports a bank CSV by the chosen columns, and remembers them for next time. */
    @PostMapping("/csv/upload")
    @PreAuthorize("hasAuthority('Manage Treasury') or hasAuthority('Admin')")
    public ResponseEntity<BankStatementUploadResponse> uploadCsv(
            @RequestParam("file") MultipartFile file,
            @RequestParam("dateColumn") String dateColumn,
            @RequestParam(value = "descriptionColumn", required = false) String descriptionColumn,
            @RequestParam(value = "referenceColumn", required = false) String referenceColumn,
            @RequestParam(value = "debitColumn", required = false) String debitColumn,
            @RequestParam(value = "creditColumn", required = false) String creditColumn,
            @RequestParam(value = "amountColumn", required = false) String amountColumn,
            @RequestParam(value = "dateFormat", required = false) String dateFormat,
            @AuthenticationPrincipal UserPrincipal principal) throws Exception {
        AppUser user = loggedInUserService.resolve(principal);
        var mapping = new com.manacommunity.api.cfbos.treasury.parser.CsvBankStatementParser.Mapping(
                dateColumn, descriptionColumn, referenceColumn, debitColumn, creditColumn, amountColumn, dateFormat);
        BankStatementUploadResponse result = reconciliationService.processCsv(
                new String(file.getBytes(), StandardCharsets.UTF_8), mapping, user.getCommunity());
        if (user.getCommunity() != null) {
            mappings.save(com.manacommunity.api.cfbos.treasury.entity.BankStatementMapping.builder()
                    .communityId(user.getCommunity().getId()).dateColumn(dateColumn).descriptionColumn(descriptionColumn)
                    .referenceColumn(referenceColumn).debitColumn(debitColumn).creditColumn(creditColumn)
                    .amountColumn(amountColumn).dateFormat(dateFormat).build());
        }
        return ResponseEntity.ok(result);
    }

    @GetMapping("/csv/mapping")
    @PreAuthorize("hasAuthority('Manage Treasury') or hasAuthority('Admin')")
    public ResponseEntity<com.manacommunity.api.cfbos.treasury.entity.BankStatementMapping> savedMapping(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        if (user.getCommunity() == null) return ResponseEntity.noContent().build();
        return mappings.findById(user.getCommunity().getId()).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    @GetMapping("/unmatched")
    @PreAuthorize("hasAuthority('Manage Treasury') or hasAuthority('Admin')")
    public ResponseEntity<List<BankStatementTransaction>> getUnmatched(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : 1L;
        return ResponseEntity.ok(reconciliationService.getUnmatchedTransactions(communityId));
    }
}
