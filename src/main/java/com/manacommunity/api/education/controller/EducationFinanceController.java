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
}
