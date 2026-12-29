package com.manacommunity.api.dev;

import com.manacommunity.api.cfbos.wallet.engine.WalletEngine;
import com.manacommunity.api.cfbos.wallet.enums.WalletTransactionType;
import com.manacommunity.api.hrm.entity.HrEmployee;
import com.manacommunity.api.hrm.entity.HrEmployeeRole;
import com.manacommunity.api.hrm.entity.HrOrganization;
import com.manacommunity.api.hrm.enums.EmploymentStatus;
import com.manacommunity.api.hrm.enums.EmploymentType;
import com.manacommunity.api.hrm.enums.HrOrganizationType;
import com.manacommunity.api.hrm.enums.HrmRole;
import com.manacommunity.api.hrm.repository.HrEmployeeRepository;
import com.manacommunity.api.hrm.repository.HrEmployeeRoleRepository;
import com.manacommunity.api.hrm.repository.HrOrganizationRepository;
import com.manacommunity.api.marketplace.entity.MarketSellerProfile;
import com.manacommunity.api.marketplace.repository.MarketSellerRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.BillingRunLineItemRepository;
import com.manacommunity.api.repository.BillingRunRepository;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.serviceplatform.entity.ServiceProvider;
import com.manacommunity.api.serviceplatform.entity.enums.ProviderType;
import com.manacommunity.api.serviceplatform.entity.enums.VerificationStatus;
import com.manacommunity.api.serviceplatform.repository.ServiceProviderRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Idempotent Dev QA fixture runner: populates missing seller, partner, HRM org,
 * guardian-student link, sample itemized maintenance invoice, and initial ManaPay
 * test wallet balance for {@code qa.*@example.test} accounts in {@code dev}.
 */
@Slf4j
@Profile("dev")
@Component
@RequiredArgsConstructor
public class DevQaFixtureRunner implements ApplicationRunner {

    private final AppUserRepository userRepository;
    private final MarketSellerRepository sellerRepository;
    private final ServiceProviderRepository serviceProviderRepository;
    private final HrOrganizationRepository hrOrganizationRepository;
    private final HrEmployeeRepository hrEmployeeRepository;
    private final HrEmployeeRoleRepository hrEmployeeRoleRepository;
    private final WalletEngine walletEngine;
    private final BillingRunRepository billingRunRepository;
    private final InvoiceRepository invoiceRepository;
    private final BillingRunLineItemRepository lineItemRepository;
    private final JdbcTemplate jdbcTemplate;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        ensureVendorFixture();
        ensurePartnerFixture();
        ensureWorkforceFixture();
        ensureResidentBillingAndWalletFixture();
        ensureParentGuardianFixture();
    }

    private void ensureVendorFixture() {
        try {
            userRepository.findByEmailIgnoreCase("qa.vendor@example.test").ifPresent(vendor -> {
                if (vendor.getCommunity() != null && sellerRepository.findByUserId(vendor.getId()).isEmpty()) {
                    sellerRepository.save(MarketSellerProfile.builder()
                            .user(vendor)
                            .community(vendor.getCommunity())
                            .businessName("QA Community Mart")
                            .sellerType(MarketSellerProfile.SellerType.LOCAL_MERCHANT)
                            .storeDescription("Verified Dev QA marketplace store")
                            .contactEmail(vendor.getEmail())
                            .contactPhone(vendor.getPhone())
                            .flatNumber(vendor.getFlatNo() != null ? vendor.getFlatNo() : "SHOP-01")
                            .kycStatus(MarketSellerProfile.KycStatus.VERIFIED)
                            .kycVerifiedAt(LocalDateTime.now())
                            .isActive(true)
                            .isOpen(true)
                            .build());
                    log.info("[DEV-QA] Seeded verified MarketSellerProfile for qa.vendor@example.test");
                }
            });
        } catch (Exception ex) {
            log.warn("[DEV-QA] Skipped vendor fixture seed: {}", ex.getMessage());
        }
    }

    private void ensurePartnerFixture() {
        try {
            userRepository.findByEmailIgnoreCase("qa.partner@example.test").ifPresent(partner -> {
                if (partner.getCommunity() != null && serviceProviderRepository.findByUserId(partner.getId()).isEmpty()) {
                    serviceProviderRepository.save(ServiceProvider.builder()
                            .user(partner)
                            .community(partner.getCommunity())
                            .providerType(ProviderType.INDIVIDUAL)
                            .businessName("QA Home Services")
                            .phone(partner.getPhone())
                            .email(partner.getEmail())
                            .bio("Verified Dev QA service provider")
                            .verificationStatus(VerificationStatus.VERIFIED)
                            .build());
                    log.info("[DEV-QA] Seeded verified ServiceProvider for qa.partner@example.test");
                }
            });
        } catch (Exception ex) {
            log.warn("[DEV-QA] Skipped partner fixture seed: {}", ex.getMessage());
        }
    }

    private void ensureWorkforceFixture() {
        try {
            userRepository.findByEmailIgnoreCase("qa.workforce@example.test").ifPresent(hrUser -> {
                Community community = hrUser.getCommunity();
                if (community == null) return;

                HrOrganization org = hrOrganizationRepository.findByCommunityId(community.getId()).stream()
                        .findFirst()
                        .orElseGet(() -> hrOrganizationRepository.save(HrOrganization.builder()
                                .communityId(community.getId())
                                .organizationName("QA Society Workforce")
                                .organizationType(HrOrganizationType.APARTMENT_ASSOCIATION)
                                .contactEmail(hrUser.getEmail())
                                .contactPhone(hrUser.getPhone())
                                .isActive(true)
                                .build()));

                HrEmployee emp = hrEmployeeRepository.findByOrganizationIdAndManaUserId(org.getId(), hrUser.getId())
                        .orElseGet(() -> hrEmployeeRepository.save(HrEmployee.builder()
                                .organization(org)
                                .manaUserId(hrUser.getId())
                                .employeeCode("QA-HR-001")
                                .firstName(hrUser.getFullName() != null ? hrUser.getFullName() : "QA Workforce")
                                .workEmail(hrUser.getEmail())
                                .phone(hrUser.getPhone())
                                .employmentType(EmploymentType.FULL_TIME)
                                .employmentStatus(EmploymentStatus.ACTIVE)
                                .joiningDate(LocalDate.now())
                                .build()));

                if (hrEmployeeRoleRepository.findByEmployeeIdInAndIsActiveTrue(List.of(emp.getId())).isEmpty()) {
                    hrEmployeeRoleRepository.save(HrEmployeeRole.builder()
                            .organizationId(org.getId())
                            .employee(emp)
                            .role(HrmRole.HR_ADMIN)
                            .grantedBy(hrUser.getId())
                            .isActive(true)
                            .build());
                }
                log.info("[DEV-QA] Verified HRM organization & HR_ADMIN employee link for qa.workforce@example.test");
            });
        } catch (Exception ex) {
            log.warn("[DEV-QA] Skipped workforce fixture seed: {}", ex.getMessage());
        }
    }

    private void ensureResidentBillingAndWalletFixture() {
        try {
            userRepository.findByEmailIgnoreCase("qa.resident@example.test").ifPresent(resident -> {
                if (resident.getCommunity() == null) return;
                if (walletEngine.getOrCreateWallet(resident.getId()).getBalance().compareTo(BigDecimal.ZERO) == 0) {
                    walletEngine.creditWallet(resident.getId(), new BigDecimal("10000.00"),
                            WalletTransactionType.TOPUP, "DEV_SIMULATOR", 0L, "Initial Dev QA test wallet balance");
                    log.info("[DEV-QA] Credited initial Rs 10,000 test balance to qa.resident@example.test");
                }
                if (invoiceRepository.findByResidentIdOrderByGeneratedAtDesc(resident.getId()).isEmpty()) {
                    DevE2eSimulatorController.buildAndSaveSampleInvoice(
                            resident, resident.getCommunity(), null,
                            billingRunRepository, invoiceRepository, lineItemRepository);
                    log.info("[DEV-QA] Seeded itemized sample maintenance invoice for qa.resident@example.test");
                }
            });
        } catch (Exception ex) {
            log.warn("[DEV-QA] Skipped resident billing/wallet fixture seed: {}", ex.getMessage());
        }
    }

    private void ensureParentGuardianFixture() {
        try {
            AppUser parent = userRepository.findByEmailIgnoreCase("qa.edu.parent@example.test").orElse(null);
            AppUser studentUser = userRepository.findByEmailIgnoreCase("qa.edu.student@example.test").orElse(null);
            if (parent == null || parent.getCommunity() == null) return;

            Long cid = parent.getCommunity().getId();
            Integer existingLinks = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM manacommunity.education_student_guardians " +
                    "WHERE community_id = ? AND guardian_user_id = ? AND status = 'ACTIVE'",
                    Integer.class, cid, parent.getId());
            if (existingLinks != null && existingLinks > 0) return;

            List<Map<String, Object>> insts = jdbcTemplate.queryForList(
                    "SELECT i.id AS institution_id, b.id AS branch_id " +
                    "FROM manacommunity.education_institutions i " +
                    "JOIN manacommunity.education_branches b ON b.institution_id = i.id AND b.community_id = i.community_id " +
                    "WHERE i.community_id = ? ORDER BY i.id, b.id LIMIT 1", cid);
            if (insts.isEmpty()) return;

            long institutionId = ((Number) insts.get(0).get("institution_id")).longValue();
            long branchId = ((Number) insts.get(0).get("branch_id")).longValue();

            List<Map<String, Object>> students = jdbcTemplate.queryForList(
                    "SELECT id FROM manacommunity.education_students " +
                    "WHERE institution_id = ? AND community_id = ? ORDER BY id LIMIT 1",
                    institutionId, cid);
            Long studentId;
            if (students.isEmpty()) {
                studentId = jdbcTemplate.queryForObject(
                        "INSERT INTO manacommunity.education_students " +
                        "(institution_id, community_id, branch_id, admission_number, given_name, family_name, admission_date, status, created_by) " +
                        "VALUES (?, ?, ?, 'QA-STU-001', 'Aarav', 'QA Student', CURRENT_DATE, 'ACTIVE', ?) RETURNING id",
                        Long.class, institutionId, cid, branchId, parent.getId());
            } else {
                studentId = ((Number) students.get(0).get("id")).longValue();
            }
            if (studentId == null) return;

            jdbcTemplate.update(
                    "INSERT INTO manacommunity.education_student_guardians " +
                    "(institution_id, community_id, student_id, guardian_user_id, relationship, status, portal_access, consented_at, created_by) " +
                    "VALUES (?, ?, ?, ?, 'PARENT', 'ACTIVE', TRUE, NOW(), ?) " +
                    "ON CONFLICT (student_id, guardian_user_id) DO UPDATE SET status = 'ACTIVE', portal_access = TRUE",
                    institutionId, cid, studentId, parent.getId(), parent.getId());

            if (studentUser != null) {
                jdbcTemplate.update(
                        "INSERT INTO manacommunity.education_student_accounts " +
                        "(institution_id, community_id, student_id, user_id, status, created_by) " +
                        "VALUES (?, ?, ?, ?, 'ACTIVE', ?) ON CONFLICT DO NOTHING",
                        institutionId, cid, studentId, studentUser.getId(), parent.getId());
            }
            log.info("[DEV-QA] Linked guardian qa.edu.parent@example.test to studentId={}", studentId);
        } catch (Exception ex) {
            log.warn("[DEV-QA] Skipped guardian fixture seed: {}", ex.getMessage());
        }
    }
}
