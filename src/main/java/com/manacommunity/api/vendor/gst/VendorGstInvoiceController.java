package com.manacommunity.api.vendor.gst;

import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.vendor.gst.VendorGstInvoiceService.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** A vendor's own GST invoices to its customers (Mana Partner → Billing). */
@RestController
@RequestMapping("/api/vendor/gst")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class VendorGstInvoiceController {

    private final VendorGstInvoiceService service;
    private final LoggedInUserService users;

    public record CancelRequest(String reason) {}

    @GetMapping("/profile")
    public ProfileView profile(@AuthenticationPrincipal UserPrincipal p) {
        return service.profile(users.resolve(p));
    }

    @PutMapping("/profile")
    public ProfileView saveProfile(@RequestBody ProfileRequest body, @AuthenticationPrincipal UserPrincipal p) {
        return service.saveProfile(users.resolve(p), body);
    }

    @GetMapping("/states")
    public Map<String, String> states() {
        return new java.util.TreeMap<>(GstRules.STATES);
    }

    @GetMapping("/invoices")
    public List<InvoiceView> list(@RequestParam(required = false) String month, @AuthenticationPrincipal UserPrincipal p) {
        return service.list(users.resolve(p), month);
    }

    @PostMapping("/invoices")
    public ResponseEntity<InvoiceView> create(@RequestBody InvoiceRequest body, @AuthenticationPrincipal UserPrincipal p) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(users.resolve(p), body));
    }

    @GetMapping("/invoices/{id}")
    public InvoiceView get(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal p) {
        return service.get(users.resolve(p), id);
    }

    @GetMapping("/invoices/{id}/pdf")
    public ResponseEntity<byte[]> pdf(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal p) {
        byte[] body = service.pdf(users.resolve(p), id);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename("invoice-" + id + ".pdf").build().toString())
                .body(body);
    }

    @PostMapping("/invoices/{id}/paid")
    public InvoiceView paid(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal p) {
        return service.markPaid(users.resolve(p), id);
    }

    @PostMapping("/invoices/{id}/cancel")
    public InvoiceView cancel(@PathVariable Long id, @RequestBody CancelRequest body, @AuthenticationPrincipal UserPrincipal p) {
        return service.cancel(users.resolve(p), id, body == null ? null : body.reason());
    }

    @GetMapping("/summary")
    public Summary summary(@RequestParam(required = false) String month, @AuthenticationPrincipal UserPrincipal p) {
        return service.summary(users.resolve(p), month);
    }
}
