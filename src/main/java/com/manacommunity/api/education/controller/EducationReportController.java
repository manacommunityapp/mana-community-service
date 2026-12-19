package com.manacommunity.api.education.controller;

import com.manacommunity.api.education.service.EducationAttendanceCorrectionService;
import com.manacommunity.api.education.service.EducationReportService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Report centre (preview + Excel/PDF export) and the attendance correction approval workflow. */
@RestController
@RequestMapping("/api/education/institutions/{institutionId}")
@RequiredArgsConstructor
public class EducationReportController {
    private final EducationReportService reports;
    private final EducationAttendanceCorrectionService corrections;

    @GetMapping("/report-center/catalog")
    public List<Map<String, Object>> catalog(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId) {
        return reports.catalog(actor, institutionId);
    }

    @GetMapping("/report-center/{code}")
    public Map<String, Object> preview(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                       @PathVariable String code, @RequestParam Map<String, String> params) {
        return reports.preview(actor, institutionId, code, filters(params));
    }

    @GetMapping("/report-center/{code}/export")
    public ResponseEntity<byte[]> export(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                         @PathVariable String code, @RequestParam(defaultValue = "xlsx") String format,
                                         @RequestParam Map<String, String> params) {
        EducationReportService.Export out = reports.export(actor, institutionId, code, format, filters(params));
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(out.filename()).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType(out.contentType()))
                .body(out.bytes());
    }

    // ---- Attendance correction approvals ----
    @PostMapping("/timetable-entries/{entryId}/attendance-corrections")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> requestCorrection(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                                 @PathVariable long entryId, @RequestBody Map<String, Object> body) {
        return corrections.request(actor, institutionId, entryId, body);
    }

    @GetMapping("/attendance-corrections")
    public List<Map<String, Object>> corrections(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                                 @RequestParam(required = false) String status) {
        return corrections.list(actor, institutionId, status);
    }

    @PostMapping("/attendance-corrections/{requestId}/decision")
    public Map<String, Object> decide(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                      @PathVariable long requestId, @RequestBody Map<String, Object> body) {
        return corrections.decide(actor, institutionId, requestId, body);
    }

    @PostMapping("/attendance-corrections/{requestId}/cancel")
    public Map<String, Object> cancel(@AuthenticationPrincipal UserPrincipal actor, @PathVariable long institutionId,
                                      @PathVariable long requestId) {
        return corrections.cancel(actor, institutionId, requestId);
    }

    private static Map<String, String> filters(Map<String, String> raw) {
        Map<String, String> out = new LinkedHashMap<>(raw);
        out.remove("format");
        return out;
    }
}
