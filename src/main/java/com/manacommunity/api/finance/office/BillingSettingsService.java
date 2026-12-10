package com.manacommunity.api.finance.office;

import org.springframework.beans.factory.annotation.Autowired;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Set;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class BillingSettingsService {

    private static final Set<String> LATE_FEE_TYPES = Set.of("NONE", "FIXED", "PERCENT");
    private static final Pattern UPI_ID = Pattern.compile("[A-Za-z0-9._-]{2,64}@[A-Za-z][A-Za-z0-9]{1,30}");
    private static final Pattern GSTIN = Pattern.compile("[0-9A-Z]{15}");
    public static final BigDecimal DEFAULT_GST_TURNOVER_THRESHOLD = new BigDecimal("2000000.00");

    private final CommunityBillingSettingsRepository settings;

    public record Input(String societyName, String address, String gstin, String footerText, String upiId,
                        Boolean showUpiQr, Boolean autoUseAdvance, String lateFeeType, BigDecimal lateFeeValue,
                        Integer lateFeeGraceDays, BigDecimal lateFeeCap, Integer lateFeeDueDays,
                        Boolean gstRegistered, BigDecimal annualTurnover, BigDecimal gstTurnoverThreshold,
                        String vacantFlatsPayerEmail) {
        public Input(String societyName, String address, String gstin, String footerText, String upiId,
                     Boolean showUpiQr, Boolean autoUseAdvance, String lateFeeType, BigDecimal lateFeeValue,
                     Integer lateFeeGraceDays, BigDecimal lateFeeCap, Integer lateFeeDueDays,
                     Boolean gstRegistered, BigDecimal annualTurnover, BigDecimal gstTurnoverThreshold) {
            this(societyName, address, gstin, footerText, upiId, showUpiQr, autoUseAdvance, lateFeeType, lateFeeValue,
                    lateFeeGraceDays, lateFeeCap, lateFeeDueDays, gstRegistered, annualTurnover, gstTurnoverThreshold, null);
        }

        public Input(String societyName, String address, String gstin, String footerText, String upiId,
                     Boolean showUpiQr, Boolean autoUseAdvance, String lateFeeType, BigDecimal lateFeeValue,
                     Integer lateFeeGraceDays, BigDecimal lateFeeCap, Integer lateFeeDueDays) {
            this(societyName, address, gstin, footerText, upiId, showUpiQr, autoUseAdvance,
                    lateFeeType, lateFeeValue, lateFeeGraceDays, lateFeeCap, lateFeeDueDays,
                    null, null, null, null);
        }
    }

    @Autowired(required = false)
    private AppUserRepository users;

    /** The society's settings, or the defaults if it has never saved any. */
    @Transactional(readOnly = true)
    public CommunityBillingSettings get(Long communityId) {
        return settings.findById(communityId).orElseGet(() -> CommunityBillingSettings.builder()
                .communityId(communityId).updatedAt(LocalDateTime.now()).build());
    }

    @Transactional
    public CommunityBillingSettings save(AppUser office, Input input) {
        Long communityId = FinanceOffice.require(office);
        String type = input.lateFeeType() == null ? "NONE" : input.lateFeeType().trim().toUpperCase();
        if (!LATE_FEE_TYPES.contains(type)) {
            throw new InvalidInputException("Late fee must be NONE, FIXED or PERCENT.");
        }
        BigDecimal value = input.lateFeeValue() == null ? BigDecimal.ZERO : input.lateFeeValue();
        if (value.signum() < 0 || value.stripTrailingZeros().scale() > 2) {
            throw new InvalidInputException("The late fee must be zero or more, in rupees and paise.");
        }
        if (type.equals("PERCENT") && value.compareTo(new BigDecimal("100")) > 0) {
            throw new InvalidInputException("A percentage late fee cannot be more than 100.");
        }
        if (!type.equals("NONE") && value.signum() == 0) {
            throw new InvalidInputException("Give the late fee amount or percentage.");
        }
        int grace = input.lateFeeGraceDays() == null ? 0 : input.lateFeeGraceDays();
        int dueDays = input.lateFeeDueDays() == null ? 15 : input.lateFeeDueDays();
        if (grace < 0 || grace > 365 || dueDays < 1 || dueDays > 90) {
            throw new InvalidInputException("Grace days must be 0 to 365 and days to pay 1 to 90.");
        }
        BigDecimal cap = input.lateFeeCap();
        if (cap != null && cap.signum() < 0) {
            throw new InvalidInputException("The cap cannot be negative.");
        }
        String upi = blank(input.upiId());
        if (upi != null && !UPI_ID.matcher(upi).matches()) {
            throw new InvalidInputException("The UPI ID should look like name@bank.");
        }
        boolean showQr = Boolean.TRUE.equals(input.showUpiQr());
        if (showQr && upi == null) {
            throw new InvalidInputException("Add the society's UPI ID to print a payment QR.");
        }
        String gstin = blank(input.gstin());
        String normalizedGstin = gstin == null ? null : gstin.toUpperCase();
        if (normalizedGstin != null && !GSTIN.matcher(normalizedGstin).matches()) {
            throw new InvalidInputException("A GSTIN has 15 letters and digits.");
        }
        if (input.annualTurnover() != null && input.annualTurnover().signum() < 0) {
            throw new InvalidInputException("Annual turnover cannot be negative.");
        }
        if (input.gstTurnoverThreshold() != null && input.gstTurnoverThreshold().signum() <= 0) {
            throw new InvalidInputException("GST turnover threshold must be positive.");
        }
        CommunityBillingSettings row = settings.findById(communityId)
                .orElseGet(() -> CommunityBillingSettings.builder().communityId(communityId).build());
        row.setSocietyName(limit(blank(input.societyName()), 150, "Society name"));
        row.setAddress(limit(blank(input.address()), 300, "Address"));
        row.setGstin(normalizedGstin);
        row.setGstRegistered(input.gstRegistered());
        row.setAnnualTurnover(input.annualTurnover());
        row.setGstTurnoverThreshold(input.gstTurnoverThreshold() != null
                ? input.gstTurnoverThreshold()
                : DEFAULT_GST_TURNOVER_THRESHOLD);
        row.setFooterText(limit(blank(input.footerText()), 300, "Footer"));
        row.setUpiId(upi);
        row.setShowUpiQr(showQr);
        row.setAutoUseAdvance(Boolean.TRUE.equals(input.autoUseAdvance()));
        row.setLateFeeType(type);
        row.setLateFeeValue(type.equals("NONE") ? BigDecimal.ZERO : value);
        row.setLateFeeGraceDays(grace);
        row.setLateFeeCap(cap);
        row.setLateFeeDueDays(dueDays);
        // Left out means unchanged, so an older app cannot clear it; an empty value does clear it.
        if (input.vacantFlatsPayerEmail() != null) {
            row.setVacantFlatsPayerEmail(accountEmail(communityId, blank(input.vacantFlatsPayerEmail())));
        }
        row.setUpdatedAt(LocalDateTime.now());
        row.setUpdatedBy(office.getId());
        return settings.save(row);
    }

    private String accountEmail(Long communityId, String email) {
        if (email != null && users != null && users.findByEmailIgnoreCase(email)
                .filter(u -> u.getCommunity() != null && communityId.equals(u.getCommunity().getId()))
                .isEmpty()) {
            throw new InvalidInputException("No account in your society has the email " + email + ".");
        }
        return email;
    }

    private static String limit(String value, int max, String what) {
        if (value != null && value.length() > max) {
            throw new InvalidInputException(what + " can be at most " + max + " characters.");
        }
        return value;
    }

    private static String blank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
