package com.manacommunity.api.education.controller;

import com.manacommunity.api.education.service.EducationDocumentService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Document templates, generated documents with signatures, expiry tracking and the public verification link. */
@RestController
@RequestMapping("/api/education")
@RequiredArgsConstructor
public class EducationDocumentController {
    private final EducationDocumentService service;

    private static final String BASE = "/institutions/{institutionId}/documents";

    @PutMapping(BASE + "/templates")
    public Map<String, Object> saveTemplate(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestBody Map<String, Object> body) {
        return service.saveTemplate(a, institutionId, body);
    }

    @GetMapping(BASE + "/templates")
    public List<Map<String, Object>> templates(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId) {
        return service.templates(a, institutionId);
    }

    @PostMapping(BASE + "/preview")
    public Map<String, Object> preview(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestBody Map<String, Object> body) {
        return service.preview(a, institutionId, body);
    }

    @PostMapping(BASE)
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> generate(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestBody Map<String, Object> body) {
        return service.generate(a, institutionId, body);
    }

    @GetMapping(BASE)
    public List<Map<String, Object>> list(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId,
                                          @RequestParam(required = false) Long studentId, @RequestParam(required = false) String status) {
        return service.list(a, institutionId, studentId, status);
    }

    @GetMapping(BASE + "/{documentId}")
    public Map<String, Object> get(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long documentId) {
        return service.get(a, institutionId, documentId);
    }

    @GetMapping(value = BASE + "/{documentId}/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> pdf(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long documentId) {
        byte[] bytes = service.pdf(a, institutionId, documentId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename("document-" + documentId + ".pdf").build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.APPLICATION_PDF)
                .body(bytes);
    }

    @PostMapping(BASE + "/{documentId}/sign")
    public Map<String, Object> sign(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long documentId) {
        return service.sign(a, institutionId, documentId);
    }

    @PostMapping(BASE + "/{documentId}/revoke")
    public Map<String, Object> revoke(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long documentId, @RequestBody Map<String, Object> body) {
        return service.revoke(a, institutionId, documentId, body);
    }

    @GetMapping(BASE + "/{documentId}/integrity")
    public Map<String, Object> integrity(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long documentId) {
        return service.integrity(a, institutionId, documentId);
    }

    @GetMapping(BASE + "/expiring")
    public List<Map<String, Object>> expiring(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestParam(defaultValue = "30") int withinDays) {
        return service.expiring(a, institutionId, withinDays);
    }

    @PutMapping("/institutions/{institutionId}/student-documents/{documentId}/expiry")
    public Map<String, Object> setStudentDocumentExpiry(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long documentId, @RequestBody Map<String, Object> body) {
        return service.setStudentDocumentExpiry(a, institutionId, documentId, body);
    }

    /** Public: anyone holding the token (printed on the document) can check it is genuine. */
    @GetMapping("/public/documents/verify/{token}")
    public Map<String, Object> verify(@PathVariable String token) {
        return service.verifyPublic(token);
    }
}
