package com.manacommunity.api.education.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.finance.wallet.service.CommunityWalletService;
import com.manacommunity.api.payments.config.RazorpayProperties;
import org.springframework.context.ApplicationEventPublisher;
import com.manacommunity.api.user.security.UserPrincipal;
import com.razorpay.Order;
import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import com.razorpay.Refund;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import org.json.JSONObject;

/** Education fee workflows backed by Mana's shared invoice and general-ledger tables. */
@Service
@RequiredArgsConstructor
public class EducationFinanceService {
    private static final String OWNER = "EDUCATION_INSTITUTION";
    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher events;
    private final ObjectMapper mapper;
    private final EducationDashboardService dashboard;
    private final CommunityWalletService walletService;
    private final RazorpayProperties razorpayProperties;
    /** While off, an approved refund of an online payment waits, as other provider refunds do. */
    @org.springframework.beans.factory.annotation.Value("${app.launch.gateway-refunds-enabled:true}")
    private boolean gatewayRefundsEnabled = true;
    @Autowired(required = false)
    private RazorpayClient razorpayClient;
    @Autowired(required = false)
    private EducationPaymentGatewayAdapter paymentAdapter;

    @Transactional(readOnly = true)
    public Map<String,Object> checkoutOptions(UserPrincipal actor,long institutionId) {
        if(actor==null||actor.getId()==null||actor.getCommunityId()==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Authentication required");
        if(paymentAdapter!=null) return paymentAdapter.resolveCheckoutOptions(actor.getCommunityId());
        return Map.of("primaryGateway","CASHFREE","gatewayOptions",List.of("CASHFREE"),"cashfreeConfigured",false,"razorpayConfigured",razorpayClient!=null,"manualPaymentEnabled",true,"manualPaymentModes",List.of("UPI","BANK_TRANSFER","CASH","CHEQUE"));
    }

    @Transactional
    public Map<String,Object> createStructure(UserPrincipal actor,long institutionId,Map<String,Object> body) {
        Scope s=admin(actor,institutionId); long year=number(body,"academicYearId");
        one("SELECT id FROM manacommunity.education_academic_years WHERE id=? AND institution_id=? AND community_id=?",year,institutionId,s.communityId);
        long id=insert("INSERT INTO manacommunity.education_fee_structures(institution_id,community_id,academic_year_id,name,currency,created_by) VALUES (?,?,?,?,?,?) RETURNING id",
                institutionId,s.communityId,year,required(body,"name"),value(body,"currency","INR").toUpperCase(Locale.ROOT),s.userId);
        audit(s,institutionId,s.userId,"CREATE","FEE_STRUCTURE",id,body);
        return one("SELECT * FROM manacommunity.education_fee_structures WHERE id=? AND community_id=?",id,s.communityId);
    }

    @Transactional
    public Map<String,Object> addFeeLine(UserPrincipal actor,long institutionId,long structureId,Map<String,Object> body) {
        Scope s=admin(actor,institutionId); one("SELECT id FROM manacommunity.education_fee_structures WHERE id=? AND institution_id=? AND community_id=? AND status='DRAFT'",structureId,institutionId,s.communityId);
        BigDecimal amount=money(body,"amount"); if(amount.signum()<0)throw bad("amount cannot be negative");
        long id=insert("INSERT INTO manacommunity.education_fee_structure_lines(structure_id,community_id,fee_code,description,amount,account_code) VALUES (?,?,?,?,?,?) RETURNING id",
                structureId,s.communityId,required(body,"feeCode").toUpperCase(Locale.ROOT),required(body,"description"),amount,value(body,"accountCode","4100"));
        audit(s,institutionId,s.userId,"ADD_LINE","FEE_STRUCTURE",structureId,body);
        return one("SELECT * FROM manacommunity.education_fee_structure_lines WHERE id=?",id);
    }

    @Transactional
    public Map<String,Object> setInstallments(UserPrincipal actor,long institutionId,long structureId,List<Map<String,Object>> items) {
        Scope s=admin(actor,institutionId); one("SELECT id FROM manacommunity.education_fee_structures WHERE id=? AND institution_id=? AND community_id=? AND status='DRAFT'",structureId,institutionId,s.communityId);
        if(items==null||items.isEmpty())throw bad("At least one installment is required");
        BigDecimal total=BigDecimal.ZERO;
        for(Map<String,Object> i:items){BigDecimal p=money(i,"percentage");if(p.signum()<=0||p.compareTo(new BigDecimal("100"))>0)throw bad("Installment percentage must be between 0 and 100"); total=total.add(p);}
        if(total.compareTo(new BigDecimal("100.00"))!=0)throw bad("Installment percentages must total 100");
        jdbc.update("DELETE FROM manacommunity.education_installment_plans WHERE structure_id=? AND community_id=?",structureId,s.communityId);
        int n=0; for(Map<String,Object> i:items){n++;jdbc.update("INSERT INTO manacommunity.education_installment_plans(structure_id,community_id,sequence_number,name,due_date,percentage) VALUES (?,?,?,?,?,?)",structureId,s.communityId,n,required(i,"name"),date(i,"dueDate"),money(i,"percentage"));}
        return Map.of("structureId",structureId,"installments",jdbc.queryForList("SELECT * FROM manacommunity.education_installment_plans WHERE structure_id=? AND community_id=? ORDER BY sequence_number",structureId,s.communityId));
    }

    @Transactional
    public Map<String,Object> activateStructure(UserPrincipal actor,long institutionId,long structureId) {
        Scope s=admin(actor,institutionId); Map<String,Object> st=one("SELECT * FROM manacommunity.education_fee_structures WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE",structureId,institutionId,s.communityId);
        int lines=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_fee_structure_lines WHERE structure_id=? AND community_id=?",Integer.class,structureId,s.communityId);
        int plans=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_installment_plans WHERE structure_id=? AND community_id=?",Integer.class,structureId,s.communityId);
        if(lines==0||plans==0)throw bad("Add fee lines and an installment plan before activation");
        jdbc.update("UPDATE manacommunity.education_fee_structures SET status='ARCHIVED',updated_at=NOW() WHERE institution_id=? AND academic_year_id=? AND status='ACTIVE' AND community_id=?",institutionId,st.get("academic_year_id"),s.communityId);
        jdbc.update("UPDATE manacommunity.education_fee_structures SET status='ACTIVE',updated_at=NOW() WHERE id=? AND community_id=?",structureId,s.communityId);
        return one("SELECT * FROM manacommunity.education_fee_structures WHERE id=? AND community_id=?",structureId,s.communityId);
    }

    @Transactional
    public Map<String,Object> requestAward(UserPrincipal actor,long institutionId,long studentId,Map<String,Object> body) {
        Scope s=admin(actor,institutionId); long year=number(body,"academicYearId");
        one("SELECT id FROM manacommunity.education_students WHERE id=? AND institution_id=? AND community_id=?",studentId,institutionId,s.communityId);
        BigDecimal amount=optionalMoney(body,"amount"), percentage=optionalMoney(body,"percentage");
        if(amount==null&&percentage==null)throw bad("Provide an award amount or percentage");
        if(amount!=null&&percentage!=null)throw bad("Provide either amount or percentage, not both");
        String kind=value(body,"awardType","").toUpperCase(Locale.ROOT);if(!Set.of("SCHOLARSHIP","CONCESSION").contains(kind))throw bad("awardType must be SCHOLARSHIP or CONCESSION");
        long id=insert("INSERT INTO manacommunity.education_student_fee_awards(institution_id,community_id,student_id,academic_year_id,award_type,description,amount,percentage,requested_by) VALUES (?,?,?,?,?,?,?,?,?) RETURNING id",institutionId,s.communityId,studentId,year,kind,required(body,"description"),amount,percentage,s.userId);
        audit(s,institutionId,s.userId,"REQUEST","FEE_AWARD",id,body);
        return one("SELECT * FROM manacommunity.education_student_fee_awards WHERE id=?",id);
    }

    @Transactional
    public Map<String,Object> reviewAward(UserPrincipal actor,long institutionId,long awardId,Map<String,Object> body) {
        Scope s=admin(actor,institutionId);String status=required(body,"status").toUpperCase(Locale.ROOT);if(!Set.of("APPROVED","REJECTED").contains(status))throw bad("status must be APPROVED or REJECTED");
        Map<String,Object> a=one("SELECT * FROM manacommunity.education_student_fee_awards WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE",awardId,institutionId,s.communityId);
        if(!"PENDING".equals(a.get("status")))throw bad("Only pending awards can be reviewed");
        jdbc.update("UPDATE manacommunity.education_student_fee_awards SET status=?,reviewed_by=?,reviewed_at=NOW(),review_note=? WHERE id=? AND community_id=?",status,s.userId,body.get("reviewNote"),awardId,s.communityId);
        audit(s,institutionId,s.userId,"REVIEW_"+status,"FEE_AWARD",awardId,body);
        return one("SELECT * FROM manacommunity.education_student_fee_awards WHERE id=?",awardId);
    }

    @Transactional
    public Map<String,Object> issueInvoice(UserPrincipal actor,long institutionId,long studentId,Map<String,Object> body) {
        Scope s=admin(actor,institutionId);long structureId=number(body,"structureId");
        Map<String,Object> st=one("SELECT * FROM manacommunity.education_fee_structures WHERE id=? AND institution_id=? AND community_id=? AND status='ACTIVE' FOR UPDATE",structureId,institutionId,s.communityId);
        Map<String,Object> student=one("SELECT * FROM manacommunity.education_students WHERE id=? AND institution_id=? AND community_id=? AND status IN ('ADMITTED','GRADUATED')",studentId,institutionId,s.communityId);
        long year=((Number)st.get("academic_year_id")).longValue();
        List<Map<String,Object>> installments=jdbc.queryForList("SELECT * FROM manacommunity.education_installment_plans WHERE structure_id=? AND community_id=? ORDER BY sequence_number",structureId,s.communityId);
        Map<String,Object> installment=null; if(body.get("installmentId")!=null){long installmentId=number(body,"installmentId");installment=one("SELECT * FROM manacommunity.education_installment_plans WHERE id=? AND structure_id=? AND community_id=?",installmentId,structureId,s.communityId);}else if(installments.size()==1)installment=installments.get(0);else throw bad("installmentId is required for this plan");
        BigDecimal ratio=((BigDecimal)installment.get("percentage")).divide(new BigDecimal("100"),8,RoundingMode.HALF_UP);
        List<Map<String,Object>> feeLines=jdbc.queryForList("SELECT * FROM manacommunity.education_fee_structure_lines WHERE structure_id=? AND community_id=? ORDER BY id",structureId,s.communityId);
        BigDecimal gross=feeLines.stream().map(l->((BigDecimal)l.get("amount")).multiply(ratio).setScale(2,RoundingMode.HALF_UP)).reduce(BigDecimal.ZERO,BigDecimal::add);
        BigDecimal award=jdbc.queryForObject("SELECT COALESCE(SUM(LEAST(COALESCE(amount,0),?)+(? * COALESCE(percentage,0)/100)),0) FROM manacommunity.education_student_fee_awards WHERE student_id=? AND academic_year_id=? AND community_id=? AND status='APPROVED'",BigDecimal.class,gross,gross,studentId,year,s.communityId);
        award=award.min(gross).setScale(2,RoundingMode.HALF_UP); BigDecimal net=gross.subtract(award).max(BigDecimal.ZERO);
        String studentName=(student.get("given_name").toString()+" "+Objects.toString(student.get("family_name"),"")).trim();
        long invoiceId=insert("INSERT INTO finance_invoice(community_id,code,status,customer_id,customer_name,doc_date,due_date,notes,terms,tax_inclusive,currency,subtotal,discount,tax,other_charges,grand_total,fund_owner_type,fund_owner_id,related_entity_type,related_entity_id,created_at,updated_at) VALUES (?,NULL,'Unpaid',NULL,?,?,?,?,'School fee invoice',FALSE,?, ?, ?,0,0, ?,?,?, 'EDUCATION_STUDENT',?,NOW(),NOW()) RETURNING id",
                s.communityId,studentName,LocalDate.now(),installment.get("due_date"),"Fee "+installment.get("name"),st.get("currency"),gross,award,net,OWNER,institutionId,studentId);
        String invoiceCode="EDU/"+institutionId+"/"+invoiceId;
        jdbc.update("UPDATE finance_invoice SET code=? WHERE id=?",invoiceCode,invoiceId);
        long feeInvoiceId=insert("INSERT INTO manacommunity.education_fee_invoices(institution_id,community_id,student_id,academic_year_id,structure_id,installment_id,invoice_id,gross_amount,discount_amount,net_amount,created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?) RETURNING id",institutionId,s.communityId,studentId,year,structureId,installment.get("id"),invoiceId,gross,award,net,s.userId);
        jdbc.update("INSERT INTO finance_invoice_line(invoice_id,item,description,qty,cost,disc,tax,line_total) VALUES (?,?,?,?,?,?,?,?)",invoiceId,"TUITION","Education fee "+installment.get("name"),1,net,award,BigDecimal.ZERO,net);
        if(net.signum()>0) events.publishEvent(new EducationLedgerPostingEvent(s.communityId,institutionId,"1200","4100",net,"Education fee invoice "+invoiceCode,"EDU_INVOICE",String.valueOf(invoiceId),LocalDate.now()));
        audit(s,institutionId,s.userId,"ISSUE","FEE_INVOICE",feeInvoiceId,Map.of("invoiceId",invoiceId,"netAmount",net));
        dashboard.notifyParents(institutionId,s.communityId,studentId,"FEE_INVOICE","School fee invoice issued","A fee invoice is due on "+installment.get("due_date"),"FEE_INVOICE",invoiceId);
        return one("SELECT fi.*,i.code AS invoice_code,i.due_date FROM manacommunity.education_fee_invoices fi JOIN finance_invoice i ON i.id=fi.invoice_id WHERE fi.id=? AND fi.community_id=?",feeInvoiceId,s.communityId);
    }

    @Transactional
    public Map<String,Object> recordPayment(UserPrincipal actor,long institutionId,long feeInvoiceId,Map<String,Object> body) {
        String method=required(body,"method").toUpperCase(Locale.ROOT);
        Scope s="GATEWAY".equals(method)?guardianPaymentScope(actor,institutionId,feeInvoiceId):admin(actor,institutionId);
        Map<String,Object> f=one("SELECT * FROM manacommunity.education_fee_invoices WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE",feeInvoiceId,institutionId,s.communityId);
        BigDecimal amount=money(body,"amount");BigDecimal outstanding=((BigDecimal)f.get("net_amount")).subtract((BigDecimal)f.get("paid_amount"));if(amount.signum()<=0||amount.compareTo(outstanding)>0)throw bad("Payment amount must be positive and no greater than the outstanding balance");
        if(!Set.of("CASH","BANK_TRANSFER","CHEQUE","UPI","GATEWAY").contains(method))throw bad("Unsupported payment method");
        String status="GATEWAY".equals(method)?"PENDING_VERIFICATION":"RECORDED";
        String reference;
        String gatewayProvider=null;
        String paymentSessionId=null;
        String gatewayKeyId=null;
        String gatewayEnv=null;
        if("GATEWAY".equals(method)){
            String requestedProvider=body.get("gatewayProvider")==null?null:body.get("gatewayProvider").toString();
            if(paymentAdapter!=null){
                String payerEmail=actor.getUsername();
                String payerPhone=body.get("payerPhone")==null?null:body.get("payerPhone").toString();
                EducationPaymentGatewayAdapter.GatewayOrderResult gw=paymentAdapter.createOrder(
                        s.communityId,institutionId,feeInvoiceId,s.userId,payerEmail,payerPhone,amount,requestedProvider);
                gatewayProvider=gw.provider();
                reference=gw.gatewayOrderId();
                paymentSessionId=gw.paymentSessionId();
                gatewayKeyId=gw.gatewayKeyId();
                gatewayEnv=gw.environment();
            }else{
                if(!walletService.isGatewayVerificationConfigured()||razorpayClient==null)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Payment gateway is unavailable");
                long minor;try{minor=amount.movePointRight(2).longValueExact();}catch(ArithmeticException e){throw bad("Gateway amount must fit in two decimal places");}
                try{Order order=razorpayClient.orders.create(new JSONObject().put("amount",minor).put("currency",razorpayProperties.getCurrency()).put("receipt","edu_"+institutionId+"_"+UUID.randomUUID().toString().replace("-","")).put("payment_capture",1).put("notes",new JSONObject().put("purpose","EDUCATION_FEE").put("institutionId",institutionId).put("feeInvoiceId",feeInvoiceId).put("communityId",s.communityId)));reference=order.get("id");if(reference==null||reference.isBlank())throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Payment gateway returned an invalid order");}
                catch(RazorpayException e){throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Payment gateway could not create an order",e);}
                gatewayProvider=EducationPaymentGatewayAdapter.PROVIDER_RAZORPAY;
                gatewayKeyId=razorpayProperties.getKeyId();
            }
        }else reference=required(body,"reference");
        long id=insert("INSERT INTO manacommunity.education_fee_payments(institution_id,community_id,fee_invoice_id,amount,method,reference,status,verified,recorded_by,gateway_provider,payment_session_id) VALUES (?,?,?,?,?,?,?,?,?,?,?) RETURNING id",institutionId,s.communityId,feeInvoiceId,amount,method,reference,status,false,s.userId,gatewayProvider,paymentSessionId);
        audit(s,institutionId,s.userId,"RECORD","FEE_PAYMENT",id,Map.of("amount",amount,"method",method,"gatewayProvider",Objects.toString(gatewayProvider,"MANUAL")));
        Map<String,Object> result=new LinkedHashMap<>(one("SELECT * FROM manacommunity.education_fee_payments WHERE id=?",id));
        if("GATEWAY".equals(method)){
            if(gatewayProvider!=null)result.put("gatewayProvider",gatewayProvider);
            if(paymentSessionId!=null)result.put("paymentSessionId",paymentSessionId);
            if(gatewayKeyId!=null)result.put("gatewayKeyId",gatewayKeyId);
            if(gatewayEnv!=null)result.put("gatewayEnvironment",gatewayEnv);
        }
        return result;
    }

    @Transactional
    public Map<String,Object> verifyPayment(UserPrincipal actor,long institutionId,long paymentId,Map<String,Object> body) {
        String decision=required(body,"decision").toUpperCase(Locale.ROOT);if(!Set.of("VERIFY","REJECT").contains(decision))throw bad("decision must be VERIFY or REJECT");
        Scope s;
        if(isInstitutionAdmin(actor,institutionId))s=admin(actor,institutionId);
        else if("VERIFY".equals(decision))s=guardianPaymentScopeForPayment(actor,institutionId,paymentId);
        else throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Institution administrator role required");
        Map<String,Object> p=one("SELECT * FROM manacommunity.education_fee_payments WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE",paymentId,institutionId,s.communityId);
        if(!Set.of("RECORDED","PENDING_VERIFICATION").contains(p.get("status")))throw bad("Payment is already reviewed");
        if("REJECT".equals(decision)){jdbc.update("UPDATE manacommunity.education_fee_payments SET status='REJECTED',verified_by=?,verified_at=NOW() WHERE id=?",s.userId,paymentId);audit(s,institutionId,s.userId,"REJECT","FEE_PAYMENT",paymentId,body);return one("SELECT * FROM manacommunity.education_fee_payments WHERE id=?",paymentId);}
        String paymentReference=null;
        if("GATEWAY".equals(p.get("method"))){
            String provider=p.get("gateway_provider")==null?EducationPaymentGatewayAdapter.PROVIDER_RAZORPAY:String.valueOf(p.get("gateway_provider"));
            String gwPayId=body.get("gatewayPaymentId")==null?null:body.get("gatewayPaymentId").toString();
            String gwSig=body.get("gatewaySignature")==null?null:body.get("gatewaySignature").toString();
            if(paymentAdapter!=null){
                paymentReference=paymentAdapter.verifyGatewayPayment(provider,String.valueOf(p.get("reference")),gwPayId,gwSig);
            }else{
                paymentReference=required(body,"gatewayPaymentId");String signature=required(body,"gatewaySignature");walletService.requireVerifiedGatewaySignature(String.valueOf(p.get("reference")),paymentReference,signature);
            }
            jdbc.update("UPDATE manacommunity.education_fee_payments SET status='VERIFIED',verified=TRUE,verified_by=?,verified_at=NOW(),gateway_payment_id=? WHERE id=?",s.userId,paymentReference,paymentId);
        }
        else jdbc.update("UPDATE manacommunity.education_fee_payments SET status='VERIFIED',verified=TRUE,verified_by=?,verified_at=NOW() WHERE id=?",s.userId,paymentId);
        long feeInvoiceId=((Number)p.get("fee_invoice_id")).longValue();Map<String,Object> f=one("SELECT * FROM manacommunity.education_fee_invoices WHERE id=? FOR UPDATE",feeInvoiceId);
        BigDecimal amount=(BigDecimal)p.get("amount");BigDecimal paid=((BigDecimal)f.get("paid_amount")).add(amount);if(paid.compareTo((BigDecimal)f.get("net_amount"))>0)throw bad("Verified payments exceed invoice balance");
        String invoiceStatus=paid.compareTo((BigDecimal)f.get("net_amount"))==0?"PAID":"PARTIAL";
        jdbc.update("UPDATE manacommunity.education_fee_invoices SET paid_amount=?,status=? WHERE id=?",paid,invoiceStatus,feeInvoiceId);
        long invoiceId=((Number)f.get("invoice_id")).longValue();jdbc.update("UPDATE finance_invoice SET status=?,payment_recorded_at=CASE WHEN ?='PAID' THEN COALESCE(payment_recorded_at,NOW()) ELSE payment_recorded_at END,updated_at=NOW() WHERE id=?",invoiceStatus,invoiceStatus,invoiceId);
        if("PAID".equals(invoiceStatus))jdbc.update("UPDATE manacommunity.education_canteen_orders SET status='ACCEPTED' WHERE fee_invoice_id=? AND status='PLACED'",feeInvoiceId);
        events.publishEvent(new EducationLedgerPostingEvent(s.communityId,institutionId,"1010","1200",amount,"Education fee payment "+p.get("reference"),"EDU_PAYMENT",String.valueOf(paymentId),LocalDate.now()));
        audit(s,institutionId,s.userId,"VERIFY","FEE_PAYMENT",paymentId,body);return one("SELECT * FROM manacommunity.education_fee_payments WHERE id=?",paymentId);
    }

    @Transactional
    public Map<String,Object> requestRefund(UserPrincipal actor,long institutionId,long feeInvoiceId,Map<String,Object> body) {
        Scope s=admin(actor,institutionId);Map<String,Object> f=one("SELECT * FROM manacommunity.education_fee_invoices WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE",feeInvoiceId,institutionId,s.communityId);
        BigDecimal amount=money(body,"amount");BigDecimal already=jdbc.queryForObject("SELECT COALESCE(SUM(amount),0) FROM manacommunity.education_fee_refunds WHERE fee_invoice_id=? AND status IN ('PENDING','APPROVED','PROCESSING','PAID')",BigDecimal.class,feeInvoiceId);
        if(amount.signum()<=0||already.add(amount).compareTo((BigDecimal)f.get("paid_amount"))>0)throw bad("Refund amount exceeds verified payments available");
        long id=insert("INSERT INTO manacommunity.education_fee_refunds(institution_id,community_id,fee_invoice_id,amount,reason,requested_by) VALUES (?,?,?,?,?,?) RETURNING id",institutionId,s.communityId,feeInvoiceId,amount,required(body,"reason"),s.userId);
        jdbc.update("UPDATE manacommunity.education_fee_invoices SET status='REFUND_PENDING' WHERE id=?",feeInvoiceId);audit(s,institutionId,s.userId,"REQUEST","FEE_REFUND",id,body);return one("SELECT * FROM manacommunity.education_fee_refunds WHERE id=?",id);
    }

    @Transactional
    public Map<String,Object> reviewRefund(UserPrincipal actor,long institutionId,long refundId,Map<String,Object> body) {
        Scope s=admin(actor,institutionId);String decision=required(body,"decision").toUpperCase(Locale.ROOT);if(!Set.of("APPROVE","REJECT","PAY").contains(decision))throw bad("decision must be APPROVE, REJECT, or PAY");
        Map<String,Object> r=one("SELECT * FROM manacommunity.education_fee_refunds WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE",refundId,institutionId,s.communityId);String current=String.valueOf(r.get("status"));
        if("APPROVE".equals(decision)){if(!"PENDING".equals(current))throw bad("Refund is not pending");jdbc.update("UPDATE manacommunity.education_fee_refunds SET status='APPROVED',reviewed_by=?,reviewed_at=NOW() WHERE id=?",s.userId,refundId);}
        else if("REJECT".equals(decision)){if(!"PENDING".equals(current))throw bad("Only pending refunds can be rejected");jdbc.update("UPDATE manacommunity.education_fee_refunds SET status='REJECTED',reviewed_by=?,reviewed_at=NOW() WHERE id=?",s.userId,refundId);jdbc.update("UPDATE manacommunity.education_fee_invoices SET status=CASE WHEN paid_amount>=net_amount THEN 'PAID' WHEN paid_amount>0 THEN 'PARTIAL' ELSE 'ISSUED' END WHERE id=?",r.get("fee_invoice_id"));}
        else {
            if(!"APPROVED".equals(current))throw bad("Only an approved refund can be paid");
            long feeInvoiceId=((Number)r.get("fee_invoice_id")).longValue();
            List<Map<String,Object>> sources=jdbc.queryForList("SELECT gateway_payment_id FROM manacommunity.education_fee_payments WHERE fee_invoice_id=? AND community_id=? AND status='VERIFIED' AND method='GATEWAY' AND gateway_payment_id IS NOT NULL AND amount>=? ORDER BY verified_at DESC",feeInvoiceId,s.communityId,r.get("amount"));
            if(!sources.isEmpty()){
                if(!gatewayRefundsEnabled)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Refunds through the payment provider are not switched on yet. The refund stays approved.");
                if(razorpayClient==null||!walletService.isGatewayVerificationConfigured())throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Verified gateway refund is unavailable");
                long minor;try{minor=((BigDecimal)r.get("amount")).movePointRight(2).longValueExact();}catch(ArithmeticException e){throw bad("Refund amount must fit two decimal places");}
                try{Refund gatewayRefund=razorpayClient.refunds.create(new JSONObject().put("payment_id",sources.get(0).get("gateway_payment_id")).put("amount",minor).put("notes",new JSONObject().put("institutionId",institutionId).put("educationRefundId",refundId).put("communityId",s.communityId)));String gatewayRefundId=gatewayRefund.get("id");if(gatewayRefundId==null||gatewayRefundId.isBlank())throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Gateway returned no refund reference");jdbc.update("UPDATE manacommunity.education_fee_refunds SET status='PROCESSING',reviewed_by=?,reviewed_at=NOW(),gateway_payment_id=?,gateway_refund_id=? WHERE id=?",s.userId,sources.get(0).get("gateway_payment_id"),gatewayRefundId,refundId);}
                catch(RazorpayException e){throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Payment gateway could not initiate the refund",e);}
            }else{
                String ref=required(body,"paymentReference");jdbc.update("UPDATE manacommunity.education_fee_refunds SET status='PAID',reviewed_by=?,reviewed_at=NOW(),payment_reference=? WHERE id=?",s.userId,ref,refundId);finalizeRefund(s,institutionId,refundId,r,feeInvoiceId,ref);
            }
        }
        audit(s,institutionId,s.userId,decision,"FEE_REFUND",refundId,body);return one("SELECT * FROM manacommunity.education_fee_refunds WHERE id=?",refundId);
    }

    @Transactional
    public Map<String,Object> refreshGatewayRefund(UserPrincipal actor,long institutionId,long refundId){Scope s=admin(actor,institutionId);Map<String,Object>r=one("SELECT * FROM manacommunity.education_fee_refunds WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE",refundId,institutionId,s.communityId);if(!"PROCESSING".equals(r.get("status")))return r;if(razorpayClient==null)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Payment gateway is unavailable");try{Refund refund=razorpayClient.refunds.fetch(String.valueOf(r.get("gateway_refund_id")));String gatewayStatus=String.valueOf(refund.get("status"));if("processed".equalsIgnoreCase(gatewayStatus)){int updated=jdbc.update("UPDATE manacommunity.education_fee_refunds SET status='PAID',payment_reference=? WHERE id=? AND status='PROCESSING'",r.get("gateway_refund_id"),refundId);if(updated==1){long feeInvoiceId=((Number)r.get("fee_invoice_id")).longValue();finalizeRefund(s,institutionId,refundId,r,feeInvoiceId,String.valueOf(r.get("gateway_refund_id")));}}else if("failed".equalsIgnoreCase(gatewayStatus)){jdbc.update("UPDATE manacommunity.education_fee_refunds SET status='APPROVED' WHERE id=? AND status='PROCESSING'",refundId);}Map<String,Object>result=one("SELECT * FROM manacommunity.education_fee_refunds WHERE id=?",refundId);result.put("gatewayStatus",gatewayStatus);return result;}catch(RazorpayException e){throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Could not refresh gateway refund status",e);}}

    private void finalizeRefund(Scope s,long institutionId,long refundId,Map<String,Object>refund,long feeInvoiceId,String reference){
        jdbc.update("UPDATE manacommunity.education_fee_invoices SET net_amount=GREATEST(0,net_amount-?),paid_amount=GREATEST(0,paid_amount-?),status=CASE WHEN net_amount<=? THEN 'REFUNDED' WHEN paid_amount>=net_amount THEN 'PAID' WHEN paid_amount>0 THEN 'PARTIAL' ELSE 'ISSUED' END WHERE id=?",refund.get("amount"),refund.get("amount"),refund.get("amount"),feeInvoiceId);
        Map<String,Object> updated=one("SELECT invoice_id,net_amount,status FROM manacommunity.education_fee_invoices WHERE id=? AND community_id=?",feeInvoiceId,s.communityId);
        String invoiceStatus="ISSUED".equals(updated.get("status"))?"Unpaid":String.valueOf(updated.get("status"));
        jdbc.update("UPDATE finance_invoice SET grand_total=?,status=?,updated_at=NOW() WHERE id=? AND community_id=?",updated.get("net_amount"),invoiceStatus,updated.get("invoice_id"),s.communityId);
        events.publishEvent(new EducationLedgerPostingEvent(s.communityId,institutionId,"4200","1010",(BigDecimal)refund.get("amount"),"Education fee refund "+reference,"EDU_REFUND",String.valueOf(refundId),LocalDate.now()));
    }

    @Transactional
    public Map<String,Object> recordExpense(UserPrincipal actor,long institutionId,Map<String,Object> body) {
        Scope s=admin(actor,institutionId);BigDecimal amount=money(body,"amount");if(amount.signum()<=0)throw bad("amount must be positive");String ref=required(body,"reference");LocalDate when=body.get("expenseDate")==null?LocalDate.now():date(body,"expenseDate");
        long id=insert("INSERT INTO manacommunity.education_expenses(institution_id,community_id,expense_date,category,description,vendor_name,amount,reference,recorded_by) VALUES (?,?,?,?,?,?,?,?,?) RETURNING id",institutionId,s.communityId,when,required(body,"category"),required(body,"description"),body.get("vendorName"),amount,ref,s.userId);
        events.publishEvent(new EducationLedgerPostingEvent(s.communityId,institutionId,"5100","1010",amount,"Education expense "+ref,"EDU_EXPENSE",String.valueOf(id),when));audit(s,institutionId,s.userId,"RECORD","EXPENSE",id,body);return one("SELECT * FROM manacommunity.education_expenses WHERE id=?",id);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> dues(UserPrincipal actor,long institutionId) {Scope s=admin(actor,institutionId);return jdbc.queryForList("SELECT fi.*,i.code AS invoice_code,i.due_date,i.customer_name FROM manacommunity.education_fee_invoices fi JOIN finance_invoice i ON i.id=fi.invoice_id WHERE fi.institution_id=? AND fi.community_id=? AND fi.status IN ('ISSUED','PARTIAL') ORDER BY i.due_date NULLS LAST",institutionId,s.communityId);}

    @Transactional(readOnly=true)
    public Map<String,Object> report(UserPrincipal actor,long institutionId) {Scope s=admin(actor,institutionId);Map<String,Object> totals=one("SELECT COALESCE(SUM(net_amount),0) AS invoiced,COALESCE(SUM(paid_amount),0) AS collected,COALESCE(SUM(net_amount-paid_amount),0) AS outstanding FROM manacommunity.education_fee_invoices WHERE institution_id=? AND community_id=?",institutionId,s.communityId);Map<String,Object> books=one("SELECT COALESCE(SUM(debit),0) AS debits,COALESCE(SUM(credit),0) AS credits FROM general_ledger_entry WHERE community_id=? AND fund_owner_type=? AND fund_owner_id=?",s.communityId,OWNER,institutionId);Map<String,Object> expenses=one("SELECT COALESCE(SUM(amount),0) AS total FROM manacommunity.education_expenses WHERE institution_id=? AND community_id=? AND status='RECORDED'",institutionId,s.communityId);return Map.of("institutionId",institutionId,"fees",totals,"ledger",books,"expenses",expenses);}

    @Transactional(readOnly=true)
    public List<Map<String,Object>> ledgerEntries(UserPrincipal actor,long institutionId) {Scope s=admin(actor,institutionId);return jdbc.queryForList("SELECT id,entry_date,voucher_number,account_code,account_name,debit,credit,description,reference_type,reference_id FROM general_ledger_entry WHERE community_id=? AND fund_owner_type=? AND fund_owner_id=? ORDER BY entry_date DESC,id DESC",s.communityId,OWNER,institutionId);}

    @Transactional(readOnly=true)
    public List<Map<String,Object>> expenses(UserPrincipal actor,long institutionId) {Scope s=admin(actor,institutionId);return jdbc.queryForList("SELECT * FROM manacommunity.education_expenses WHERE institution_id=? AND community_id=? ORDER BY expense_date DESC,id DESC",institutionId,s.communityId);}

    @Transactional(readOnly=true)
    public List<Map<String,Object>> structures(UserPrincipal actor,long institutionId) {
        Scope s=admin(actor,institutionId);
        return jdbc.queryForList("SELECT * FROM manacommunity.education_fee_structures WHERE institution_id=? AND community_id=? ORDER BY created_at DESC,id DESC",institutionId,s.communityId);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> feeLines(UserPrincipal actor,long institutionId,long structureId) {
        Scope s=admin(actor,institutionId);
        one("SELECT id FROM manacommunity.education_fee_structures WHERE id=? AND institution_id=? AND community_id=?",structureId,institutionId,s.communityId);
        return jdbc.queryForList("SELECT * FROM manacommunity.education_fee_structure_lines WHERE structure_id=? AND community_id=? ORDER BY id",structureId,s.communityId);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> installmentsList(UserPrincipal actor,long institutionId,long structureId) {
        Scope s=admin(actor,institutionId);
        one("SELECT id FROM manacommunity.education_fee_structures WHERE id=? AND institution_id=? AND community_id=?",structureId,institutionId,s.communityId);
        return jdbc.queryForList("SELECT * FROM manacommunity.education_installment_plans WHERE structure_id=? AND community_id=? ORDER BY sequence_number",structureId,s.communityId);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> feeAwards(UserPrincipal actor,long institutionId) {
        Scope s=admin(actor,institutionId);
        return jdbc.queryForList("SELECT a.*,st.given_name,st.family_name FROM manacommunity.education_student_fee_awards a JOIN manacommunity.education_students st ON st.id=a.student_id AND st.community_id=a.community_id WHERE a.institution_id=? AND a.community_id=? ORDER BY a.created_at DESC",institutionId,s.communityId);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> invoicePayments(UserPrincipal actor,long institutionId,long feeInvoiceId) {
        Scope s;
        if(isInstitutionAdmin(actor,institutionId)) s=admin(actor,institutionId);
        else s=guardianPaymentScope(actor,institutionId,feeInvoiceId);
        return jdbc.queryForList("SELECT * FROM manacommunity.education_fee_payments WHERE institution_id=? AND community_id=? AND fee_invoice_id=? ORDER BY id DESC",institutionId,s.communityId,feeInvoiceId);
    }

    @Transactional
    public Map<String,Object> createScholarshipProgram(UserPrincipal actor,long institutionId,Map<String,Object> body) {
        Scope s=admin(actor,institutionId);
        long year=number(body,"academicYearId");
        one("SELECT id FROM manacommunity.education_academic_years WHERE id=? AND institution_id=? AND community_id=?",year,institutionId,s.communityId);
        String scope=value(body,"scope","INSTITUTION").toUpperCase(Locale.ROOT);
        if(!Set.of("INSTITUTION","NETWORK").contains(scope))throw bad("scope must be INSTITUTION or NETWORK");
        String awardType=value(body,"awardType","SCHOLARSHIP").toUpperCase(Locale.ROOT);
        if(!Set.of("SCHOLARSHIP","CONCESSION").contains(awardType))throw bad("awardType must be SCHOLARSHIP or CONCESSION");
        BigDecimal amount=optionalMoney(body,"amount"), pct=optionalMoney(body,"percentage");
        if((amount==null&&pct==null)||(amount!=null&&pct!=null))throw bad("Provide either amount or percentage");
        LocalDate deadline=date(body,"applicationDeadline");
        String status=value(body,"status","OPEN").toUpperCase(Locale.ROOT);
        if(!Set.of("DRAFT","OPEN","CLOSED").contains(status))throw bad("Invalid program status");
        long id=insert("INSERT INTO manacommunity.education_scholarship_programs(institution_id,community_id,academic_year_id,name,provider_name,description,eligibility_criteria,scope,award_type,amount,percentage,application_deadline,status,created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?) RETURNING id",
                institutionId,s.communityId,year,required(body,"name"),required(body,"providerName"),body.get("description"),body.get("eligibilityCriteria"),scope,awardType,amount,pct,Date.valueOf(deadline),status,s.userId);
        return one("SELECT * FROM manacommunity.education_scholarship_programs WHERE id=?",id);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> institutionScholarshipPrograms(UserPrincipal actor,long institutionId) {
        if(actor==null||actor.getId()==null||actor.getCommunityId()==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Authentication required");
        return jdbc.queryForList("SELECT p.*,manacommunity.education_verified_institution_name(p.institution_id) AS institution_name FROM manacommunity.education_scholarship_programs p WHERE p.institution_id=? AND p.community_id=? ORDER BY p.application_deadline,p.id DESC",institutionId,actor.getCommunityId());
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> networkScholarshipPrograms(UserPrincipal actor) {
        if(actor==null||actor.getId()==null||actor.getCommunityId()==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Authentication required");
        return jdbc.queryForList("SELECT p.*,manacommunity.education_verified_institution_name(p.institution_id) AS institution_name FROM manacommunity.education_scholarship_programs p WHERE (p.community_id=? OR (p.scope='NETWORK' AND p.status='OPEN' AND manacommunity.education_verified_institution_status(p.institution_id)='VERIFIED')) ORDER BY p.application_deadline,p.id DESC",actor.getCommunityId());
    }

    @Transactional
    public Map<String,Object> applyScholarship(UserPrincipal actor,long programId,long studentId,Map<String,Object> body) {
        if(actor==null||actor.getId()==null||actor.getCommunityId()==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Authentication required");
        long callerCid=actor.getCommunityId(), callerUid=actor.getId();
        Map<String,Object> prog=one("SELECT * FROM manacommunity.education_scholarship_programs WHERE id=? AND status='OPEN'",programId);
        if(!Objects.equals(((Number)prog.get("community_id")).longValue(),callerCid) && !"NETWORK".equals(prog.get("scope")))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Scholarship program is not open to external communities");
        Map<String,Object> stu=one("SELECT * FROM manacommunity.education_students WHERE id=? AND community_id=?",studentId,callerCid);
        long stuInst=((Number)stu.get("institution_id")).longValue();
        boolean allowed=isInstitutionAdmin(actor,stuInst) || hasStudentOrGuardianAccess(callerUid,callerCid,stuInst,studentId);
        if(!allowed)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Student, guardian, or admin access is required");
        long id=insert("INSERT INTO manacommunity.education_scholarship_applications(program_id,institution_id,community_id,student_id,applicant_community_id,applicant_user_id,statement) VALUES (?,?,?,?,?,?,?) ON CONFLICT(program_id,student_id) DO UPDATE SET statement=EXCLUDED.statement,status='APPLIED',created_at=NOW() RETURNING id",
                programId,((Number)prog.get("institution_id")).longValue(),((Number)prog.get("community_id")).longValue(),studentId,callerCid,callerUid,body.get("statement"));
        return one("SELECT * FROM manacommunity.education_scholarship_applications WHERE id=?",id);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> scholarshipProgramApplications(UserPrincipal actor,long institutionId,long programId) {
        Scope s=admin(actor,institutionId);
        one("SELECT id FROM manacommunity.education_scholarship_programs WHERE id=? AND institution_id=? AND community_id=?",programId,institutionId,s.communityId);
        return jdbc.queryForList("SELECT a.*,s.given_name,s.family_name,s.admission_number FROM manacommunity.education_scholarship_applications a JOIN manacommunity.education_students s ON s.id=a.student_id WHERE a.program_id=? AND a.institution_id=? AND a.community_id=? ORDER BY a.created_at DESC",programId,institutionId,s.communityId);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> studentScholarshipApplications(UserPrincipal actor,long institutionId,long studentId) {
        if(actor==null||actor.getId()==null||actor.getCommunityId()==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Authentication required");
        long cid=actor.getCommunityId();
        if(!isInstitutionAdmin(actor,institutionId)&&!hasStudentOrGuardianAccess(actor.getId(),cid,institutionId,studentId))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Student, guardian, or admin access is required");
        return jdbc.queryForList("SELECT a.*,p.name AS program_name,p.provider_name,p.amount,p.percentage FROM manacommunity.education_scholarship_applications a JOIN manacommunity.education_scholarship_programs p ON p.id=a.program_id WHERE a.student_id=? AND a.applicant_community_id=? ORDER BY a.created_at DESC",studentId,cid);
    }

    @Transactional
    public Map<String,Object> reviewScholarshipApplication(UserPrincipal actor,long institutionId,long applicationId,Map<String,Object> body) {
        Scope s=admin(actor,institutionId);
        String status=required(body,"status").toUpperCase(Locale.ROOT);
        if(!Set.of("SHORTLISTED","AWARDED","REJECTED").contains(status))throw bad("status must be SHORTLISTED, AWARDED, or REJECTED");
        Map<String,Object> app=one("SELECT a.*,p.academic_year_id,p.award_type,p.name AS program_name,p.amount,p.percentage FROM manacommunity.education_scholarship_applications a JOIN manacommunity.education_scholarship_programs p ON p.id=a.program_id WHERE a.id=? AND a.institution_id=? AND a.community_id=? FOR UPDATE",applicationId,institutionId,s.communityId);
        jdbc.update("UPDATE manacommunity.education_scholarship_applications SET status=?,reviewed_by=?,reviewed_at=NOW(),review_note=? WHERE id=?",status,s.userId,body.get("reviewNote"),applicationId);
        if("AWARDED".equals(status) && Objects.equals(((Number)app.get("applicant_community_id")).longValue(),s.communityId)) {
            Integer sameInst=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_students WHERE id=? AND institution_id=? AND community_id=?",Integer.class,app.get("student_id"),institutionId,s.communityId);
            if(sameInst!=null&&sameInst>0) {
                jdbc.update("INSERT INTO manacommunity.education_student_fee_awards(institution_id,community_id,student_id,academic_year_id,award_type,description,amount,percentage,requested_by,status,reviewed_by,reviewed_at,review_note) VALUES (?,?,?,?,?,?,?,?,?,'APPROVED',?,NOW(),'Auto-credited from scholarship award')",
                        institutionId,s.communityId,app.get("student_id"),app.get("academic_year_id"),app.get("award_type"),"Scholarship: "+app.get("program_name"),app.get("amount"),app.get("percentage"),s.userId,s.userId);
            }
        }
        return one("SELECT * FROM manacommunity.education_scholarship_applications WHERE id=?",applicationId);
    }

    private boolean hasStudentOrGuardianAccess(long userId,long cid,long institutionId,long studentId) {
        Integer n=jdbc.queryForObject("SELECT (SELECT COUNT(*) FROM manacommunity.education_student_accounts WHERE institution_id=? AND community_id=? AND student_id=? AND user_id=?)+(SELECT COUNT(*) FROM manacommunity.education_student_guardians WHERE institution_id=? AND community_id=? AND student_id=? AND guardian_user_id=? AND status='ACTIVE' AND portal_access=TRUE)",Integer.class,institutionId,cid,studentId,userId,institutionId,cid,studentId,userId);
        return n!=null&&n>0;
    }

    @Transactional
    public Map<String,Object> generateCampusDues(UserPrincipal actor,long institutionId,Map<String,Object> body) {
        Scope s=admin(actor,institutionId);
        BigDecimal dailyFine=body.get("dailyFine")==null?new BigDecimal("10.00"):money(body,"dailyFine");
        List<Map<String,Object>> overdueLoans=jdbc.queryForList("""
            SELECT l.id AS loan_id,l.student_id,b.title,GREATEST(1,(CURRENT_DATE-l.due_on)) AS days_overdue,
                   e.academic_year_id,st.given_name,st.family_name
            FROM manacommunity.education_library_loans l
            JOIN manacommunity.education_library_books b ON b.id=l.book_id
            JOIN manacommunity.education_students st ON st.id=l.student_id
            JOIN manacommunity.education_student_enrollments e ON e.student_id=l.student_id AND e.institution_id=l.institution_id AND e.community_id=l.community_id AND e.status='ACTIVE'
            WHERE l.institution_id=? AND l.community_id=? AND l.status='ISSUED' AND l.due_on<CURRENT_DATE
            """,institutionId,s.communityId);
        int created=0;
        for(Map<String,Object> loan:overdueLoans) {
            int days=((Number)loan.get("days_overdue")).intValue();
            BigDecimal fine=dailyFine.multiply(BigDecimal.valueOf(days)).setScale(2,RoundingMode.HALF_UP);
            long studentId=((Number)loan.get("student_id")).longValue();
            long yearId=((Number)loan.get("academic_year_id")).longValue();
            String studentName=(loan.get("given_name")+" "+Objects.toString(loan.get("family_name"),"")).trim();
            long invId=insert("INSERT INTO finance_invoice(community_id,code,status,customer_name,doc_date,due_date,notes,terms,tax_inclusive,currency,subtotal,discount,tax,other_charges,grand_total,fund_owner_type,fund_owner_id,related_entity_type,related_entity_id,created_at,updated_at) VALUES (?,NULL,'Unpaid',?,CURRENT_DATE,CURRENT_DATE+7,?,'Library overdue fine',FALSE,'INR',?,0,0,0,?,?,?,'EDUCATION_LIBRARY_FINE',?,NOW(),NOW()) RETURNING id",
                    s.communityId,studentName,"Overdue book: "+loan.get("title"),fine,fine,OWNER,institutionId,loan.get("loan_id"));
            String code="EDU/FINE/"+invId;
            jdbc.update("UPDATE finance_invoice SET code=? WHERE id=?",code,invId);
            jdbc.update("INSERT INTO manacommunity.education_fee_invoices(institution_id,community_id,student_id,academic_year_id,structure_id,installment_id,invoice_id,gross_amount,discount_amount,net_amount,created_by) VALUES (?,?,?,?,NULL,NULL,?,?,0,?,?)",
                    institutionId,s.communityId,studentId,yearId,invId,fine,fine,s.userId);
            created++;
        }
        return Map.of("generatedInvoices",created);
    }

    @Transactional(readOnly=true)
    public Map<String,Object> invoiceReceipt(UserPrincipal actor,long institutionId,long feeInvoiceId) {
        Scope s=isInstitutionAdmin(actor,institutionId)?admin(actor,institutionId):guardianPaymentScope(actor,institutionId,feeInvoiceId);
        Map<String,Object> inv=one("SELECT fi.*,i.code AS invoice_code,i.doc_date,i.due_date,i.customer_name,inst.name AS institution_name FROM manacommunity.education_fee_invoices fi JOIN finance_invoice i ON i.id=fi.invoice_id JOIN manacommunity.education_institutions inst ON inst.id=fi.institution_id WHERE fi.id=? AND fi.institution_id=? AND fi.community_id=?",feeInvoiceId,institutionId,s.communityId);
        List<Map<String,Object>> payments=jdbc.queryForList("SELECT id,amount,method,reference,status,verified_at FROM manacommunity.education_fee_payments WHERE fee_invoice_id=? AND community_id=? ORDER BY id",feeInvoiceId,s.communityId);
        Map<String,Object> out=new LinkedHashMap<>(inv);
        out.put("payments",payments);
        out.put("printableFormat","FEE_RECEIPT_V1");
        return out;
    }

    @Transactional(readOnly=true)
    public byte[] invoiceReceiptPdf(UserPrincipal actor,long institutionId,long feeInvoiceId) {
        Map<String,Object> r=invoiceReceipt(actor,institutionId,feeInvoiceId);
        List<String> lines=new ArrayList<>();
        lines.add("Institution: "+Objects.toString(r.get("institution_name"),""));
        lines.add("Invoice Code: "+Objects.toString(r.get("invoice_code"),"")+"  |  Status: "+Objects.toString(r.get("status"),""));
        lines.add("Student / Payer: "+Objects.toString(r.get("customer_name"),""));
        lines.add("Invoice Date: "+Objects.toString(r.get("doc_date"),"")+"  |  Due Date: "+Objects.toString(r.get("due_date"),""));
        lines.add("Gross: INR "+Objects.toString(r.get("gross_amount"),"0")+"  |  Discount: INR "+Objects.toString(r.get("discount_amount"),"0")+"  |  Net: INR "+Objects.toString(r.get("net_amount"),"0")+"  |  Paid: INR "+Objects.toString(r.get("paid_amount"),"0"));
        Object paymentsObj=r.get("payments");
        if(paymentsObj instanceof List<?> plist && !plist.isEmpty()) {
            lines.add("Recorded Payments:");
            for(Object item:plist) {
                if(item instanceof Map<?,?> pm) lines.add("  - #"+pm.get("id")+" | "+pm.get("method")+" | INR "+pm.get("amount")+" | Ref: "+pm.get("reference")+" | "+pm.get("status"));
            }
        }
        return EducationPdfRenderer.renderDocument("OFFICIAL FEE RECEIPT","Fee Invoice #"+feeInvoiceId,lines,"Mana Community Education Finance Receipt");
    }

    @Transactional
    public Map<String,Object> createRecurringPlan(UserPrincipal actor,long institutionId,Map<String,Object> body) {
        Scope s=admin(actor,institutionId);
        String type=required(body,"chargeType").toUpperCase(Locale.ROOT);
        if(!Set.of("HOSTEL","MESS","TRANSPORT","CANTEEN").contains(type))throw bad("chargeType must be HOSTEL, MESS, TRANSPORT, or CANTEEN");
        String cycle=value(body,"billingCycle","MONTHLY").toUpperCase(Locale.ROOT);
        if(!Set.of("MONTHLY","TERM","QUARTERLY").contains(cycle))throw bad("billingCycle must be MONTHLY, TERM, or QUARTERLY");
        BigDecimal amount=money(body,"amount");if(amount.signum()<=0)throw bad("amount must be positive");
        Long branchId=body.get("branchId")==null?null:number(body,"branchId");
        long id=insert("INSERT INTO manacommunity.education_recurring_billing_plans(institution_id,community_id,branch_id,charge_type,name,amount,currency,billing_cycle,created_by) VALUES (?,?,?,?,?,?,?,?,?) RETURNING id",
                institutionId,s.communityId,branchId,type,required(body,"name"),amount,value(body,"currency","INR"),cycle,s.userId);
        return one("SELECT * FROM manacommunity.education_recurring_billing_plans WHERE id=? AND community_id=?",id,s.communityId);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> recurringPlans(UserPrincipal actor,long institutionId) {
        Scope s=admin(actor,institutionId);
        return jdbc.queryForList("SELECT * FROM manacommunity.education_recurring_billing_plans WHERE institution_id=? AND community_id=? ORDER BY id DESC",institutionId,s.communityId);
    }

    @Transactional
    public Map<String,Object> generateRecurringBilling(UserPrincipal actor,long institutionId,Map<String,Object> body) {
        Scope s=admin(actor,institutionId);
        String period=required(body,"billingPeriod");
        LocalDate dueDate=body.get("dueDate")==null?LocalDate.now().plusDays(10):date(body,"dueDate");
        Long filterPlanId=body.get("planId")==null?null:number(body,"planId");
        return generateRecurringBillingSystem(institutionId,s.communityId,s.userId,period,dueDate,filterPlanId);
    }

    /** System-callable recurring billing generator shared by API & EducationBillingScheduler. */
    @Transactional
    public Map<String,Object> generateRecurringBillingSystem(long institutionId,long communityId,long actorUserId,String period,LocalDate dueDate,Long filterPlanId) {
        List<Map<String,Object>> plans=filterPlanId==null
                ? jdbc.queryForList("SELECT * FROM manacommunity.education_recurring_billing_plans WHERE institution_id=? AND community_id=? AND active=TRUE",institutionId,communityId)
                : jdbc.queryForList("SELECT * FROM manacommunity.education_recurring_billing_plans WHERE id=? AND institution_id=? AND community_id=? AND active=TRUE",filterPlanId,institutionId,communityId);
        int generated=0, skipped=0;
        for(Map<String,Object> plan:plans) {
            long planId=((Number)plan.get("id")).longValue();
            String type=String.valueOf(plan.get("charge_type"));
            BigDecimal amount=(BigDecimal)plan.get("amount");
            String studentSql;
            if("TRANSPORT".equals(type)) {
                studentSql="SELECT ta.student_id,st.given_name,st.family_name,e.academic_year_id FROM manacommunity.education_transport_assignments ta JOIN manacommunity.education_students st ON st.id=ta.student_id JOIN manacommunity.education_student_enrollments e ON e.student_id=ta.student_id AND e.institution_id=ta.institution_id AND e.community_id=ta.community_id AND e.status='ACTIVE' WHERE ta.institution_id=? AND ta.community_id=? AND ta.status='ACTIVE'";
            } else if("CANTEEN".equals(type)) {
                studentSql="SELECT DISTINCT co.student_id,st.given_name,st.family_name,e.academic_year_id FROM manacommunity.education_canteen_orders co JOIN manacommunity.education_students st ON st.id=co.student_id JOIN manacommunity.education_student_enrollments e ON e.student_id=co.student_id AND e.institution_id=co.institution_id AND e.community_id=co.community_id AND e.status='ACTIVE' WHERE co.institution_id=? AND co.community_id=? AND co.status<>'CANCELLED'";
            } else {
                studentSql="SELECT ha.student_id,st.given_name,st.family_name,e.academic_year_id FROM manacommunity.education_hostel_allocations ha JOIN manacommunity.education_students st ON st.id=ha.student_id JOIN manacommunity.education_student_enrollments e ON e.student_id=ha.student_id AND e.institution_id=ha.institution_id AND e.community_id=ha.community_id AND e.status='ACTIVE' WHERE ha.institution_id=? AND ha.community_id=? AND ha.status='ACTIVE'";
            }
            List<Map<String,Object>> candidates=jdbc.queryForList(studentSql,institutionId,communityId);
            for(Map<String,Object> c:candidates) {
                long sid=((Number)c.get("student_id")).longValue();
                Integer already=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_recurring_billing_runs WHERE plan_id=? AND student_id=? AND billing_period=?",Integer.class,planId,sid,period);
                if(already!=null&&already>0){skipped++;continue;}
                long yearId=((Number)c.get("academic_year_id")).longValue();
                String studentName=(c.get("given_name")+" "+Objects.toString(c.get("family_name"),"")).trim();
                long invId=insert("INSERT INTO finance_invoice(community_id,code,status,customer_name,doc_date,due_date,notes,terms,tax_inclusive,currency,subtotal,discount,tax,other_charges,grand_total,fund_owner_type,fund_owner_id,related_entity_type,related_entity_id,created_at,updated_at) VALUES (?,NULL,'Unpaid',?,CURRENT_DATE,?,?,?,FALSE,?,?,0,0,0,?,?,?,'EDUCATION_RECURRING_FEE',?,NOW(),NOW()) RETURNING id",
                        communityId,studentName,Date.valueOf(dueDate),plan.get("name")+" ("+period+")",type+" recurring billing",plan.get("currency"),amount,amount,OWNER,institutionId,sid);
                String code="EDU/"+type.substring(0,3)+"/"+invId;
                jdbc.update("UPDATE finance_invoice SET code=? WHERE id=?",code,invId);
                long feeInvId=insert("INSERT INTO manacommunity.education_fee_invoices(institution_id,community_id,student_id,academic_year_id,structure_id,installment_id,invoice_id,gross_amount,discount_amount,net_amount,created_by) VALUES (?,?,?,?,NULL,NULL,?,?,0,?,?) RETURNING id",
                        institutionId,communityId,sid,yearId,invId,amount,amount,actorUserId);
                jdbc.update("INSERT INTO manacommunity.education_recurring_billing_runs(institution_id,community_id,plan_id,student_id,billing_period,fee_invoice_id) VALUES (?,?,?,?,?,?)",
                        institutionId,communityId,planId,sid,period,feeInvId);
                events.publishEvent(new EducationLedgerPostingEvent(communityId,institutionId,"1200","4100",amount,plan.get("name")+" "+period,"EDU_RECURRING",String.valueOf(invId),LocalDate.now()));
                dashboard.notifyParents(institutionId,communityId,sid,"RECURRING_FEE","Recurring "+type+" fee issued",plan.get("name")+" for "+period+" due "+dueDate,"FEE_INVOICE",feeInvId);
                generated++;
            }
        }
        return Map.of("billingPeriod",period,"generatedInvoices",generated,"skippedAlreadyBilled",skipped);
    }

    @Transactional
    public Map<String,Object> createDunningRule(UserPrincipal actor,long institutionId,Map<String,Object> body) {
        Scope s=admin(actor,institutionId);
        int grace=body.get("graceDays")==null?7:((Number)body.get("graceDays")).intValue();
        int freq=body.get("reminderFrequencyDays")==null?7:((Number)body.get("reminderFrequencyDays")).intValue();
        BigDecimal flat=body.get("lateFeeFlat")==null?BigDecimal.ZERO:money(body,"lateFeeFlat");
        BigDecimal pct=body.get("lateFeePercent")==null?BigDecimal.ZERO:money(body,"lateFeePercent");
        if(grace<0||freq<1||flat.signum()<0||pct.signum()<0||pct.compareTo(new BigDecimal("100"))>0)throw bad("Invalid dunning rule thresholds");
        long id=insert("INSERT INTO manacommunity.education_fee_dunning_rules(institution_id,community_id,name,grace_days,late_fee_flat,late_fee_percent,reminder_frequency_days,created_by) VALUES (?,?,?,?,?,?,?,?) RETURNING id",
                institutionId,s.communityId,required(body,"name"),grace,flat,pct,freq,s.userId);
        return one("SELECT * FROM manacommunity.education_fee_dunning_rules WHERE id=? AND community_id=?",id,s.communityId);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> dunningRules(UserPrincipal actor,long institutionId) {
        Scope s=admin(actor,institutionId);
        return jdbc.queryForList("SELECT * FROM manacommunity.education_fee_dunning_rules WHERE institution_id=? AND community_id=? ORDER BY id DESC",institutionId,s.communityId);
    }

    @Transactional
    public Map<String,Object> runDunning(UserPrincipal actor,long institutionId) {
        Scope s=admin(actor,institutionId);
        return runDunningSystem(institutionId,s.communityId);
    }

    /** System-callable overdue dunning evaluator shared by API & EducationBillingScheduler. */
    @Transactional
    public Map<String,Object> runDunningSystem(long institutionId,long communityId) {
        List<Map<String,Object>> rules=jdbc.queryForList("SELECT * FROM manacommunity.education_fee_dunning_rules WHERE institution_id=? AND community_id=? AND active=TRUE ORDER BY grace_days DESC",institutionId,communityId);
        int reminders=0; BigDecimal totalLateFees=BigDecimal.ZERO;
        if(rules.isEmpty()) return Map.of("evaluatedRules",0,"remindersQueued",0,"totalLateFeesApplied",totalLateFees);
        for(Map<String,Object> rule:rules) {
            long ruleId=((Number)rule.get("id")).longValue();
            int grace=((Number)rule.get("grace_days")).intValue();
            int freq=((Number)rule.get("reminder_frequency_days")).intValue();
            BigDecimal flat=(BigDecimal)rule.get("late_fee_flat");
            BigDecimal pct=(BigDecimal)rule.get("late_fee_percent");
            List<Map<String,Object>> overdue=jdbc.queryForList("""
                    SELECT fi.id,fi.student_id,fi.invoice_id,fi.net_amount,fi.paid_amount,i.due_date,i.code
                    FROM manacommunity.education_fee_invoices fi
                    JOIN finance_invoice i ON i.id=fi.invoice_id
                    WHERE fi.institution_id=? AND fi.community_id=? AND fi.status IN ('ISSUED','PARTIAL')
                      AND i.due_date + (? * INTERVAL '1 day') <= CURRENT_DATE
                      AND NOT EXISTS (
                          SELECT 1 FROM manacommunity.education_fee_dunning_logs dl
                          WHERE dl.fee_invoice_id=fi.id AND dl.rule_id=? AND dl.sent_at >= NOW() - (? * INTERVAL '1 day')
                      )
                    """,institutionId,communityId,grace,ruleId,freq);
            for(Map<String,Object> inv:overdue) {
                long feeInvId=((Number)inv.get("id")).longValue();
                long studentId=((Number)inv.get("student_id")).longValue();
                BigDecimal outstanding=((BigDecimal)inv.get("net_amount")).subtract((BigDecimal)inv.get("paid_amount"));
                BigDecimal fee=flat.add(outstanding.multiply(pct).divide(new BigDecimal("100"),2,RoundingMode.HALF_UP)).setScale(2,RoundingMode.HALF_UP);
                if(fee.signum()>0) {
                    jdbc.update("UPDATE manacommunity.education_fee_invoices SET net_amount=net_amount+?,updated_at=NOW() WHERE id=? AND community_id=?",fee,feeInvId,communityId);
                    jdbc.update("UPDATE finance_invoice SET other_charges=other_charges+?,grand_total=grand_total+?,updated_at=NOW() WHERE id=?",fee,fee,inv.get("invoice_id"));
                    totalLateFees=totalLateFees.add(fee);
                }
                jdbc.update("INSERT INTO manacommunity.education_fee_dunning_logs(institution_id,community_id,rule_id,fee_invoice_id,late_fee_applied) VALUES (?,?,?,?,?)",
                        institutionId,communityId,ruleId,feeInvId,fee);
                dashboard.notifyParents(institutionId,communityId,studentId,"FEE_OVERDUE","Overdue fee notice ("+inv.get("code")+")","Invoice "+inv.get("code")+" is past due"+(fee.signum()>0?". Late fee applied: INR "+fee:"."),"FEE_INVOICE",feeInvId);
                reminders++;
            }
        }
        return Map.of("evaluatedRules",rules.size(),"remindersQueued",reminders,"totalLateFeesApplied",totalLateFees);
    }

    private void audit(Scope s,long institutionId,long actor,String action,String type,long id,Object detail){try{jdbc.update("INSERT INTO manacommunity.education_finance_audit(institution_id,community_id,actor_id,action,entity_type,entity_id,details) VALUES (?,?,?,?,?,?,?::jsonb)",institutionId,s.communityId,actor,action,type,id,mapper.writeValueAsString(detail));}catch(JsonProcessingException e){throw new IllegalArgumentException("Could not serialize finance audit detail",e);}}
    private Scope guardianPaymentScope(UserPrincipal actor,long institutionId,long feeInvoiceId){if(actor==null||actor.getId()==null||actor.getCommunityId()==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Authentication required");try{Long cid=jdbc.queryForObject("SELECT fi.community_id FROM manacommunity.education_fee_invoices fi JOIN manacommunity.education_student_guardians g ON g.student_id=fi.student_id AND g.institution_id=fi.institution_id AND g.community_id=fi.community_id JOIN manacommunity.education_institutions i ON i.id=fi.institution_id AND i.community_id=fi.community_id WHERE fi.id=? AND fi.institution_id=? AND fi.community_id=? AND g.guardian_user_id=? AND g.status='ACTIVE' AND g.portal_access=TRUE AND i.status='VERIFIED'",Long.class,feeInvoiceId,institutionId,actor.getCommunityId(),actor.getId());return new Scope(cid,actor.getId());}catch(org.springframework.dao.EmptyResultDataAccessException e){throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Active guardian access to this student is required");}}
    private Scope guardianPaymentScopeForPayment(UserPrincipal actor,long institutionId,long paymentId){if(actor==null||actor.getId()==null||actor.getCommunityId()==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Authentication required");try{Long cid=jdbc.queryForObject("SELECT fi.community_id FROM manacommunity.education_fee_payments p JOIN manacommunity.education_fee_invoices fi ON fi.id=p.fee_invoice_id JOIN manacommunity.education_student_guardians g ON g.student_id=fi.student_id AND g.institution_id=fi.institution_id AND g.community_id=fi.community_id JOIN manacommunity.education_institutions i ON i.id=fi.institution_id AND i.community_id=fi.community_id WHERE p.id=? AND p.institution_id=? AND p.community_id=? AND p.method='GATEWAY' AND g.guardian_user_id=? AND g.status='ACTIVE' AND g.portal_access=TRUE AND i.status='VERIFIED'",Long.class,paymentId,institutionId,actor.getCommunityId(),actor.getId());return new Scope(cid,actor.getId());}catch(org.springframework.dao.EmptyResultDataAccessException e){throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Active guardian access to this payment is required");}}
    private boolean isInstitutionAdmin(UserPrincipal actor,long institutionId){if(actor==null||actor.getCommunityId()==null||actor.getId()==null)return false;if(authorities(actor).contains("ROLE_SUPER_ADMIN")||authorities(actor).contains("SUPER_ADMIN"))return true;Integer n=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_institution_members m JOIN manacommunity.education_institutions i ON i.id=m.institution_id AND i.community_id=m.community_id WHERE m.institution_id=? AND m.community_id=? AND m.user_id=? AND m.status='ACTIVE' AND m.role IN ('OWNER','ADMIN','PRINCIPAL','FINANCE_OFFICER') AND i.status='VERIFIED'",Integer.class,institutionId,actor.getCommunityId(),actor.getId());return n!=null&&n>0;}
    private Scope admin(UserPrincipal actor,long institutionId){if(actor==null||actor.getCommunityId()==null||actor.getId()==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Authentication required");long cid=actor.getCommunityId();String institutionStatus;try{institutionStatus=jdbc.queryForObject("SELECT status FROM manacommunity.education_institutions WHERE id=? AND community_id=?",String.class,institutionId,cid);}catch(org.springframework.dao.EmptyResultDataAccessException e){throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Institution not found");}if(!"VERIFIED".equals(institutionStatus))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Institution verification is required for financial operations");if(!authorities(actor).contains("ROLE_SUPER_ADMIN")&&!authorities(actor).contains("SUPER_ADMIN")){try{String role=jdbc.queryForObject("SELECT role FROM manacommunity.education_institution_members WHERE institution_id=? AND community_id=? AND user_id=? AND status='ACTIVE'",String.class,institutionId,cid,actor.getId());if(!Set.of("OWNER","ADMIN","PRINCIPAL","FINANCE_OFFICER").contains(role))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Institution administrator or finance officer role required");}catch(org.springframework.dao.EmptyResultDataAccessException e){throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Active institution membership required");}}return new Scope(cid,actor.getId());}
    private Set<String> authorities(UserPrincipal actor){return actor.getAuthorities().stream().map(a->a.getAuthority().toUpperCase(Locale.ROOT)).collect(Collectors.toSet());}
    private Map<String,Object> one(String q,Object...a){try{return jdbc.queryForMap(q,a);}catch(org.springframework.dao.EmptyResultDataAccessException e){throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Education finance record not found");}}
    private long insert(String q,Object...a){return jdbc.queryForObject(q,Long.class,a);}
    private String required(Map<String,Object>b,String k){Object v=b.get(k);if(v==null||v.toString().isBlank())throw bad(k+" is required");return v.toString().trim();}
    private String value(Map<String,Object>b,String k,String d){Object v=b.get(k);return b.get(k)==null?d:v.toString();}
    private long number(Map<String,Object>b,String k){Object v=b.get(k);if(v instanceof Number n)return n.longValue();throw bad(k+" must be numeric");}
    private BigDecimal money(Map<String,Object>b,String k){Object v=b.get(k);try{return new BigDecimal(v.toString()).setScale(2,RoundingMode.HALF_UP);}catch(Exception e){throw bad(k+" must be a valid amount");}}
    private BigDecimal optionalMoney(Map<String,Object>b,String k){return b.get(k)==null?null:money(b,k);}
    private LocalDate date(Map<String,Object>b,String k){try{return LocalDate.parse(required(b,k));}catch(Exception e){throw bad(k+" must be an ISO date");}}
    private ResponseStatusException bad(String m){return new ResponseStatusException(HttpStatus.BAD_REQUEST,m);}
    private record Scope(long communityId,long userId){}
}
