package com.manacommunity.api.education.controller;

import com.manacommunity.api.education.service.EducationFinanceService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/education/institutions/{institutionId}/finance")
@RequiredArgsConstructor
public class EducationFinanceController {
    private final EducationFinanceService service;

    @PostMapping("/fee-structures") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> createStructure(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object> body){return service.createStructure(actor,institutionId,body);}
    @PostMapping("/fee-structures/{structureId}/lines") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> addLine(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long structureId,@RequestBody Map<String,Object> body){return service.addFeeLine(actor,institutionId,structureId,body);}
    @PutMapping("/fee-structures/{structureId}/installments")
    public Map<String,Object> installments(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long structureId,@RequestBody List<Map<String,Object>> body){return service.setInstallments(actor,institutionId,structureId,body);}
    @PostMapping("/fee-structures/{structureId}/activate")
    public Map<String,Object> activate(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long structureId){return service.activateStructure(actor,institutionId,structureId);}
    @PostMapping("/students/{studentId}/fee-awards") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> requestAward(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId,@RequestBody Map<String,Object> body){return service.requestAward(actor,institutionId,studentId,body);}
    @PostMapping("/fee-awards/{awardId}/review")
    public Map<String,Object> reviewAward(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long awardId,@RequestBody Map<String,Object> body){return service.reviewAward(actor,institutionId,awardId,body);}
    @PostMapping("/students/{studentId}/invoices") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> issueInvoice(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId,@RequestBody Map<String,Object> body){return service.issueInvoice(actor,institutionId,studentId,body);}
    @PostMapping("/invoices/{feeInvoiceId}/payments") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> recordPayment(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long feeInvoiceId,@RequestBody Map<String,Object> body){return service.recordPayment(actor,institutionId,feeInvoiceId,body);}
    @PostMapping("/payments/{paymentId}/review")
    public Map<String,Object> verifyPayment(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long paymentId,@RequestBody Map<String,Object> body){return service.verifyPayment(actor,institutionId,paymentId,body);}
    @PostMapping("/invoices/{feeInvoiceId}/refunds") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> requestRefund(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long feeInvoiceId,@RequestBody Map<String,Object> body){return service.requestRefund(actor,institutionId,feeInvoiceId,body);}
    @PostMapping("/refunds/{refundId}/review")
    public Map<String,Object> reviewRefund(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long refundId,@RequestBody Map<String,Object> body){return service.reviewRefund(actor,institutionId,refundId,body);}
    @PostMapping("/refunds/{refundId}/refresh-gateway-status")
    public Map<String,Object> refreshRefund(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long refundId){return service.refreshGatewayRefund(actor,institutionId,refundId);}
    @PostMapping("/expenses") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> recordExpense(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object> body){return service.recordExpense(actor,institutionId,body);}
    @GetMapping("/dues")
    public List<Map<String,Object>> dues(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId){return service.dues(actor,institutionId);}
    @GetMapping("/reports/summary")
    public Map<String,Object> report(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId){return service.report(actor,institutionId);}
    @GetMapping("/ledger")
    public List<Map<String,Object>> ledger(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId){return service.ledgerEntries(actor,institutionId);}
    @GetMapping("/expenses")
    public List<Map<String,Object>> expenses(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId){return service.expenses(actor,institutionId);}
    @GetMapping("/fee-structures")
    public List<Map<String,Object>> feeStructures(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId){return service.structures(actor,institutionId);}
    @GetMapping("/fee-structures/{structureId}/lines")
    public List<Map<String,Object>> feeLines(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long structureId){return service.feeLines(actor,institutionId,structureId);}
    @GetMapping("/fee-structures/{structureId}/installments")
    public List<Map<String,Object>> feeInstallments(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long structureId){return service.installmentsList(actor,institutionId,structureId);}
    @GetMapping("/fee-awards")
    public List<Map<String,Object>> feeAwards(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId){return service.feeAwards(actor,institutionId);}
    @GetMapping("/invoices/{feeInvoiceId}/payments")
    public List<Map<String,Object>> invoicePayments(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long feeInvoiceId){return service.invoicePayments(actor,institutionId,feeInvoiceId);}

    @PostMapping("/scholarships/programs") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> createScholarshipProgram(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object> body){return service.createScholarshipProgram(actor,institutionId,body);}
    @GetMapping("/scholarships/programs")
    public List<Map<String,Object>> institutionScholarshipPrograms(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId){return service.institutionScholarshipPrograms(actor,institutionId);}
    @GetMapping("/scholarships/programs/{programId}/applications")
    public List<Map<String,Object>> scholarshipApplications(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long programId){return service.scholarshipProgramApplications(actor,institutionId,programId);}
    @PostMapping("/scholarships/applications/{applicationId}/review")
    public Map<String,Object> reviewScholarshipApplication(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long applicationId,@RequestBody Map<String,Object> body){return service.reviewScholarshipApplication(actor,institutionId,applicationId,body);}
    @GetMapping("/students/{studentId}/scholarship-applications")
    public List<Map<String,Object>> studentScholarshipApplications(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long studentId){return service.studentScholarshipApplications(actor,institutionId,studentId);}

    @PostMapping("/generate-campus-dues")
    public Map<String,Object> generateCampusDues(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody(required=false) Map<String,Object> body){return service.generateCampusDues(actor,institutionId,body==null?Map.of():body);}
    @GetMapping("/invoices/{feeInvoiceId}/receipt")
    public Map<String,Object> invoiceReceipt(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long feeInvoiceId){return service.invoiceReceipt(actor,institutionId,feeInvoiceId);}
    @GetMapping(value="/invoices/{feeInvoiceId}/pdf", produces=org.springframework.http.MediaType.APPLICATION_PDF_VALUE)
    public org.springframework.http.ResponseEntity<byte[]> invoiceReceiptPdf(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@PathVariable long feeInvoiceId){
        return org.springframework.http.ResponseEntity.ok().header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"fee-receipt-"+feeInvoiceId+".pdf\"").body(service.invoiceReceiptPdf(actor,institutionId,feeInvoiceId));
    }

    @PostMapping("/recurring-plans") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> createRecurringPlan(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object> body){return service.createRecurringPlan(actor,institutionId,body);}
    @GetMapping("/recurring-plans")
    public List<Map<String,Object>> recurringPlans(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId){return service.recurringPlans(actor,institutionId);}
    @PostMapping("/recurring-billing/generate")
    public Map<String,Object> generateRecurringBilling(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object> body){return service.generateRecurringBilling(actor,institutionId,body);}

    @PostMapping("/dunning-rules") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> createDunningRule(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId,@RequestBody Map<String,Object> body){return service.createDunningRule(actor,institutionId,body);}
    @GetMapping("/dunning-rules")
    public List<Map<String,Object>> dunningRules(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId){return service.dunningRules(actor,institutionId);}
    @PostMapping("/dunning/run")
    public Map<String,Object> runDunning(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId){return service.runDunning(actor,institutionId);}

    @GetMapping("/checkout-options")
    public Map<String,Object> checkoutOptions(@AuthenticationPrincipal UserPrincipal actor,@PathVariable long institutionId){return service.checkoutOptions(actor,institutionId);}
}
