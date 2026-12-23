package com.manacommunity.api.hrm.service;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import com.manacommunity.api.hrm.entity.HrEmployee;
import com.manacommunity.api.hrm.entity.HrOrganization;
import com.manacommunity.api.hrm.entity.HrPayrollRun;
import com.manacommunity.api.hrm.entity.HrPayslip;
import com.manacommunity.api.hrm.repository.HrPayrollRunRepository;
import com.manacommunity.api.hrm.repository.HrPayslipRepository;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Month;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/** Payslip PDFs and the bank advice file for paying a payroll run's net salaries. */
@Service
public class HrPayrollDocumentService {

    private static final Set<String> PAYABLE_RUN_STATUSES = Set.of("APPROVED", "PAID");

    private static final Font TITLE = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 15, new Color(22, 52, 92));
    private static final Font LABEL = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9, Color.BLACK);
    private static final Font BODY = FontFactory.getFont(FontFactory.HELVETICA, 9, Color.BLACK);
    private static final Font HEAD = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9, Color.WHITE);
    private static final Font NET = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 12, new Color(22, 52, 92));
    private static final Color HEAD_BG = new Color(22, 52, 92);

    private final HrPayslipRepository payslipRepository;
    private final HrPayrollRunRepository payrollRunRepository;

    public HrPayrollDocumentService(HrPayslipRepository payslipRepository, HrPayrollRunRepository payrollRunRepository) {
        this.payslipRepository = payslipRepository;
        this.payrollRunRepository = payrollRunRepository;
    }

    /** The payslip, checked to belong to the organisation. */
    @Transactional(readOnly = true)
    public HrPayslip requirePayslip(Long orgId, Long payslipId) {
        HrPayslip slip = payslipRepository.findById(payslipId)
                .orElseThrow(() -> new EntityNotFoundException("Payslip not found"));
        if (!Objects.equals(slip.getOrganizationId(), orgId)) {
            throw new AccessDeniedException("Payslip does not belong to this organization");
        }
        return slip;
    }

    @Transactional(readOnly = true)
    public byte[] payslipPdf(Long orgId, Long payslipId) {
        return renderPayslip(requirePayslip(orgId, payslipId));
    }

    byte[] renderPayslip(HrPayslip slip) {
        HrEmployee emp = slip.getEmployee();
        HrPayrollRun run = slip.getPayrollRun();
        HrOrganization org = emp != null ? emp.getOrganization() : null;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4, 36, 36, 36, 36);
        try {
            PdfWriter.getInstance(doc, out);
            doc.open();
            Paragraph title = new Paragraph(org != null && org.getOrganizationName() != null
                    ? org.getOrganizationName() : "Payslip", TITLE);
            title.setAlignment(Element.ALIGN_CENTER);
            doc.add(title);
            if (org != null && org.getAddress() != null) {
                Paragraph addr = new Paragraph(org.getAddress(), BODY);
                addr.setAlignment(Element.ALIGN_CENTER);
                doc.add(addr);
            }
            Paragraph period = new Paragraph("Payslip for " + periodLabel(run), LABEL);
            period.setAlignment(Element.ALIGN_CENTER);
            period.setSpacingAfter(10);
            doc.add(period);

            PdfPTable info = new PdfPTable(4);
            info.setWidthPercentage(100);
            addPair(info, "Employee", emp != null ? fullName(emp) : "-");
            addPair(info, "Employee code", emp != null ? text(emp.getEmployeeCode()) : "-");
            addPair(info, "Designation", emp != null && emp.getDesignation() != null
                    ? text(emp.getDesignation().getDesignationName()) : "-");
            addPair(info, "Date of joining", emp != null && emp.getJoiningDate() != null ? emp.getJoiningDate().toString() : "-");
            addPair(info, "PAN", emp != null ? mask(emp.getPanNumber(), 4) : "-");
            addPair(info, "UAN", emp != null ? text(emp.getUanNumber()) : "-");
            addPair(info, "ESIC number", emp != null ? text(emp.getEsicNumber()) : "-");
            addPair(info, "Bank account", emp != null ? mask(emp.getBankAccountNumber(), 4) : "-");
            addPair(info, "Working days", String.valueOf(n(slip.getWorkingDays())));
            addPair(info, "Paid days", String.valueOf(n(slip.getPaidDays())));
            addPair(info, "Loss-of-pay days", String.valueOf(n(slip.getLossOfPayDays())));
            addPair(info, "Tax regime", text(slip.getTaxRegime()));
            info.setSpacingAfter(10);
            doc.add(info);

            List<String[]> earnings = new ArrayList<>();
            earnings.add(row("Basic", slip.getBasicSalary()));
            earnings.add(row("House rent allowance", slip.getHra()));
            earnings.add(row("Dearness allowance", slip.getDa()));
            earnings.add(row("Special allowance", slip.getSpecialAllowance()));
            earnings.add(row("Other allowances", slip.getOtherAllowances()));
            List<String[]> deductions = new ArrayList<>();
            deductions.add(row("Provident fund", slip.getPfEmployee()));
            deductions.add(row("ESI", slip.getEsiEmployee()));
            deductions.add(row("Professional tax", slip.getProfessionalTax()));
            deductions.add(row("Income tax (TDS)", slip.getTds()));
            deductions.add(row("Other deductions", slip.getOtherDeductions()));

            PdfPTable table = new PdfPTable(new float[]{3, 1.4f, 3, 1.4f});
            table.setWidthPercentage(100);
            head(table, "Earnings");
            head(table, "Amount (Rs)");
            head(table, "Deductions");
            head(table, "Amount (Rs)");
            for (int i = 0; i < Math.max(earnings.size(), deductions.size()); i++) {
                String[] e = i < earnings.size() ? earnings.get(i) : new String[]{"", ""};
                String[] d = i < deductions.size() ? deductions.get(i) : new String[]{"", ""};
                cell(table, e[0], BODY, Element.ALIGN_LEFT);
                cell(table, e[1], BODY, Element.ALIGN_RIGHT);
                cell(table, d[0], BODY, Element.ALIGN_LEFT);
                cell(table, d[1], BODY, Element.ALIGN_RIGHT);
            }
            cell(table, "Gross earnings", LABEL, Element.ALIGN_LEFT);
            cell(table, amount(slip.getGrossSalary()), LABEL, Element.ALIGN_RIGHT);
            cell(table, "Total deductions", LABEL, Element.ALIGN_LEFT);
            cell(table, amount(slip.getTotalDeductions()), LABEL, Element.ALIGN_RIGHT);
            table.setSpacingAfter(8);
            doc.add(table);

            if (n(slip.getReimbursementsPaid()).signum() > 0) {
                doc.add(new Paragraph("Reimbursements paid with this salary: Rs " + amount(slip.getReimbursementsPaid()), BODY));
            }
            Paragraph net = new Paragraph("Net pay: Rs " + amount(slip.getNetSalary()), NET);
            net.setSpacingBefore(6);
            doc.add(net);
            Paragraph employer = new Paragraph("Employer contributions (not deducted from pay): PF Rs "
                    + amount(slip.getPfEmployer()) + ", ESI Rs " + amount(slip.getEsiEmployer()), BODY);
            employer.setSpacingBefore(6);
            doc.add(employer);
            if (slip.getProjectedAnnualTax() != null) {
                doc.add(new Paragraph("TDS is based on a projected taxable income of Rs "
                        + amount(slip.getProjectedAnnualTaxable()) + " and projected tax of Rs "
                        + amount(slip.getProjectedAnnualTax()) + " for the financial year.", BODY));
            }
            Paragraph foot = new Paragraph("This is a computer-generated payslip and needs no signature.", BODY);
            foot.setSpacingBefore(14);
            doc.add(foot);
        } catch (Exception e) {
            throw new IllegalStateException("Could not generate payslip PDF", e);
        } finally {
            if (doc.isOpen()) {
                doc.close();
            }
        }
        return out.toByteArray();
    }

    /**
     * A bank advice (bulk NEFT upload) CSV for an approved run: one line per payslip with a net amount.
     * Employees without complete bank details are listed with status MISSING_BANK_DETAILS so HR can fix
     * them before upload; they must not be paid from this file.
     */
    @Transactional(readOnly = true)
    public BankAdvice bankAdvice(Long orgId, Long runId) {
        HrPayrollRun run = payrollRunRepository.findById(runId)
                .orElseThrow(() -> new EntityNotFoundException("Payroll run not found"));
        if (!Objects.equals(run.getOrganizationId(), orgId)) {
            throw new AccessDeniedException("Payroll run does not belong to this organization");
        }
        if (!PAYABLE_RUN_STATUSES.contains(run.getStatus())) {
            throw new IllegalStateException("Bank advice is available only after the payroll run is approved");
        }
        StringBuilder csv = new StringBuilder(
                "Sr No,Employee Code,Employee Name,Beneficiary Name,Account Number,IFSC,Amount,Narration,Status\n");
        int sr = 0;
        int missing = 0;
        BigDecimal total = BigDecimal.ZERO;
        String narration = "Salary " + periodLabel(run);
        for (HrPayslip slip : payslipRepository.findByPayrollRunId(runId)) {
            BigDecimal net = n(slip.getNetSalary());
            if (net.signum() <= 0) {
                continue;
            }
            HrEmployee emp = slip.getEmployee();
            boolean complete = emp != null && notBlank(emp.getBankAccountNumber()) && notBlank(emp.getBankIfsc());
            String status = complete ? "READY" : "MISSING_BANK_DETAILS";
            if (complete) {
                total = total.add(net);
            } else {
                missing++;
            }
            String beneficiary = emp == null ? "" : notBlank(emp.getBankAccountName()) ? emp.getBankAccountName() : fullName(emp);
            csv.append(++sr).append(',')
                    .append(csvField(emp == null ? "" : emp.getEmployeeCode())).append(',')
                    .append(csvField(emp == null ? "" : fullName(emp))).append(',')
                    .append(csvField(beneficiary)).append(',')
                    .append(csvField(emp == null ? "" : text(emp.getBankAccountNumber(), ""))).append(',')
                    .append(csvField(emp == null ? "" : text(emp.getBankIfsc(), ""))).append(',')
                    .append(amount(net)).append(',')
                    .append(csvField(narration)).append(',')
                    .append(status).append('\n');
        }
        return new BankAdvice(csv.toString(), sr, missing, total.setScale(2, RoundingMode.HALF_UP),
                "bank-advice-" + run.getPayrollYear() + "-" + String.format("%02d", run.getPayrollMonth()) + ".csv");
    }

    public record BankAdvice(String csv, int rows, int missingBankDetails, BigDecimal readyTotal, String fileName) {
    }

    // ---------------------------------------------------------------- helpers

    /** Quotes a CSV field and defuses spreadsheet formulas (a leading =, +, - or @). */
    static String csvField(String value) {
        String v = value == null ? "" : value;
        if (!v.isEmpty() && "=+-@\t\r".indexOf(v.charAt(0)) >= 0) {
            v = "'" + v;
        }
        return "\"" + v.replace("\"", "\"\"") + "\"";
    }

    static String mask(String value, int visible) {
        if (value == null || value.isBlank()) {
            return "-";
        }
        String v = value.trim();
        if (v.length() <= visible) {
            return v;
        }
        return "X".repeat(v.length() - visible) + v.substring(v.length() - visible);
    }

    private static String periodLabel(HrPayrollRun run) {
        if (run == null || run.getPayrollMonth() == null || run.getPayrollYear() == null) {
            return "-";
        }
        return Month.of(run.getPayrollMonth()).getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " " + run.getPayrollYear();
    }

    private static String fullName(HrEmployee emp) {
        String first = emp.getFirstName() == null ? "" : emp.getFirstName();
        String last = emp.getLastName() == null ? "" : emp.getLastName();
        return (first + " " + last).trim();
    }

    private static String[] row(String label, BigDecimal value) {
        return new String[]{label, amount(value)};
    }

    private static String amount(BigDecimal value) {
        return n(value).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static BigDecimal n(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static int n(Integer value) {
        return value == null ? 0 : value;
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    private static String text(String value) {
        return text(value, "-");
    }

    private static String text(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private static void addPair(PdfPTable table, String label, String value) {
        cell(table, label, LABEL, Element.ALIGN_LEFT);
        cell(table, value, BODY, Element.ALIGN_LEFT);
    }

    private static void head(PdfPTable table, String text) {
        PdfPCell c = new PdfPCell(new Phrase(text, HEAD));
        c.setBackgroundColor(HEAD_BG);
        c.setPadding(5);
        table.addCell(c);
    }

    private static void cell(PdfPTable table, String text, Font font, int align) {
        PdfPCell c = new PdfPCell(new Phrase(text == null ? "" : text, font));
        c.setHorizontalAlignment(align);
        c.setPadding(4);
        table.addCell(c);
    }
}
