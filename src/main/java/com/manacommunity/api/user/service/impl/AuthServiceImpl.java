package com.manacommunity.api.user.service.impl;

import com.manacommunity.api.security.AuditAction;

import com.manacommunity.api.security.AuditModule;

import com.manacommunity.api.security.AuditService;

import com.manacommunity.api.user.security.SessionService;

import static com.manacommunity.api.constants.PermissionConstants.*;
import com.manacommunity.api.user.dto.AuthResponse;
import com.manacommunity.api.user.dto.KycRequest;
import com.manacommunity.api.user.dto.LoginRequest;
import com.manacommunity.api.user.dto.RegisterRequest;
import com.manacommunity.api.user.dto.ResetPasswordRequest;
import com.manacommunity.api.exception.*;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Role;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.repository.RoleRepository;
import com.manacommunity.api.security.AuditLogService;
import com.manacommunity.api.security.JwtTokenProvider;
import com.manacommunity.api.security.PasswordPolicy;
import com.manacommunity.api.security.TokenBlacklistService;
import com.manacommunity.api.user.service.AuthService;
import com.manacommunity.api.service.CommunityModuleService;
import com.manacommunity.api.service.RolePermissionService;
import com.manacommunity.api.service.OtpService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Set;

@Slf4j
@Service
public class AuthServiceImpl implements AuthService {

    // ── Brute-force lockout policy ────────────────────────────────────────
    private static final int MAX_ATTEMPTS_USER = 5;
    private static final int MAX_ATTEMPTS_ADMIN = 3;
    private static final Duration LOCK_DURATION = Duration.ofMinutes(15);
    private static final Set<String> ADMIN_ROLES = Set.of(ROLE_ADMIN, ROLE_SUPER_ADMIN, ROLE_COMMUNITY_ADMIN);

    @Autowired
    private AppUserRepository userRepository;
    @Autowired
    private CommunityRepository communityRepository;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JwtTokenProvider jwtTokenProvider;
    @Autowired
    private AuditLogService auditLog;
    @Autowired
    private com.manacommunity.api.security.AuditService auditService;
    @Autowired
    private com.manacommunity.api.user.security.SessionService sessionService;
    @Autowired
    private com.manacommunity.api.service.FieldEncryptionService fieldEncryptionService;
    @Autowired
    private CommunityModuleService communityModuleService;
    @Autowired(required = false)
    private RolePermissionService rolePermissionService;
    @Autowired
    private TokenBlacklistService tokenBlacklistService;
    @Autowired
    private OtpService otpService;
    @Autowired
    private com.manacommunity.api.service.CommunityBlockConfigService blockConfigService;
    @Autowired
    private com.manacommunity.api.service.NotificationManagementService notificationService;
    @Autowired
    private com.manacommunity.api.privacy.ConsentRecordRepository consentRecordRepository;
    @Autowired
    private com.manacommunity.api.security.CaptchaVerificationService captchaVerificationService;
    @Autowired
    private com.manacommunity.api.email.EmailService emailService;
    @Autowired
    private com.manacommunity.api.email.EmailTemplateRenderer emailRenderer;
    @Autowired
    private com.manacommunity.api.email.EmailSupport emailSupport;
    @Autowired
    private com.manacommunity.api.security.RsaKeyService rsaKeyService;
    @Autowired(required = false)
    private com.manacommunity.api.security.CommunityMembershipService communityMembershipService;
    @org.springframework.beans.factory.annotation.Value("${mana.kyc.gov-id-storage-enabled:false}")
    private boolean govIdStorageEnabled;

    @Override
    public void sendSignupOtp(String rawEmail, String phone) {
        if (rawEmail == null || rawEmail.trim().isEmpty()) {
            throw new ManaCommunityException("Email address is required", HttpStatus.BAD_REQUEST, "INVALID_EMAIL");
        }
        String email = rawEmail.trim().toLowerCase();

        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new DuplicateResourceException("User", "email", email);
        }

        if (phone != null && !phone.trim().isEmpty() && userRepository.existsByPhone(phone.trim())) {
            throw new DuplicateResourceException("User", "phone", phone.trim());
        }

        com.manacommunity.api.dto.otp.OtpResponse otpResp = otpService.send(email, "User");
        if (!otpResp.success()) {
            throw new ManaCommunityException(
                    otpResp.message() != null ? otpResp.message() : "Failed to send verification code.",
                    HttpStatus.BAD_REQUEST, "OTP_SEND_FAILED");
        }
    }

    @Override
    @Transactional
    public void verifySignupOtp(String rawEmail, String rawPhone, String code) {
        if (rawEmail == null || rawEmail.trim().isEmpty()) {
            throw new ManaCommunityException("Email address is required", HttpStatus.BAD_REQUEST, "INVALID_EMAIL");
        }
        String email = rawEmail.trim().toLowerCase();

        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new DuplicateResourceException("User", "email", email);
        }

        if (rawPhone != null && !rawPhone.trim().isEmpty() && userRepository.existsByPhone(rawPhone.trim())) {
            throw new DuplicateResourceException("User", "phone", rawPhone.trim());
        }

        if (code == null || code.trim().isEmpty()) {
            throw new ManaCommunityException("Verification code is required", HttpStatus.BAD_REQUEST, "INVALID_OTP");
        }

        com.manacommunity.api.dto.otp.OtpResponse otpResp = otpService.verify(email, code.trim());
        if (!otpResp.verified() && !otpResp.success()) {
            throw new ManaCommunityException(
                    otpResp.message() != null ? otpResp.message() : "Incorrect or expired verification code.",
                    HttpStatus.BAD_REQUEST, "INVALID_OTP");
        }
    }

    @Override
    @Transactional
    public AuthResponse registerUser(RegisterRequest request) {

        // Bot protection — verify CAPTCHA token when app.captcha.enabled=true.
        captchaVerificationService.verify(request.getCaptchaToken());

        // DPDP Act 2023 s.6 — explicit consent to Privacy Notice is mandatory.
        if (request.getConsentToPrivacyNotice() == null || !request.getConsentToPrivacyNotice()) {
            throw new ManaCommunityException(
                "You must accept the Privacy Notice before registering.",
                HttpStatus.BAD_REQUEST, "CONSENT_REQUIRED");
        }

        // 0. Assert the registrant's email was verified via OTP before reaching this step.
        //    The frontend calls POST /api/otp/verify at step 3, which consumes the code and
        //    marks it verified. assertEmailVerified checks that flag rather than re-consuming.
        String email = request.getEmail() == null ? "" : request.getEmail().trim().toLowerCase();
        otpService.assertEmailVerified(email);

        // 1. Verify Community (via Invite Code or selected Community ID)
        // Both are optional: without either, the user registers as an unlinked
        // account (community == null) and can join a community later.
        final String inviteCode = request.getInviteCode() == null ? "" : request.getInviteCode().trim();
        Community community = null;
        if (!inviteCode.isEmpty()) {
            community = communityRepository.findByInviteCode(inviteCode)
                    .orElseThrow(() -> new InvalidInviteCodeException(inviteCode));
        } else if (request.getCommunityId() != null) {
            community = communityRepository.findById(request.getCommunityId())
                    .filter(c -> !Boolean.FALSE.equals(c.getActive()))
                    .orElseThrow(() -> new ResourceNotFoundException("Community", "id", String.valueOf(request.getCommunityId())));
        }

        // 2. Duplicate email / phone check (both are UNIQUE in DB)
        if (userRepository.existsByEmailIgnoreCase(email))
            throw new DuplicateResourceException("User", "email", email);

        if (userRepository.existsByPhone(request.getPhone()))
            throw new DuplicateResourceException("User", "phone", request.getPhone());

        // 2c. Validate block name and flat number against community block config FIRST.
        //     This ensures the submitted block/flat actually exists in this community's
        //     layout before we check if it is already taken (non-APARTMENT communities
        //     with no block config skip this step automatically).
        if (community != null) {
            if (request.getBlock() == null || request.getBlock().isBlank()
                    || request.getFlatNo() == null || request.getFlatNo().isBlank()) {
                throw new ManaCommunityException(
                        "Block and flat number are required when joining a community.",
                        HttpStatus.BAD_REQUEST, "INVALID_UNIT");
            }
            try {
                blockConfigService.validateBlockAndFlat(
                        community.getId(),
                        request.getBlock(),
                        request.getFlatNo()
                );
            } catch (IllegalArgumentException ex) {
                throw new ManaCommunityException(ex.getMessage(), HttpStatus.BAD_REQUEST, "INVALID_UNIT");
            }
        }

        // 2d. Now that the flat is confirmed valid, check it is not already taken
        //     (one registration per flat per community).
        boolean unitExists = community != null
                && userRepository.existsByCommunityIdAndBlockIgnoreCaseAndFlatNoIgnoreCase(
                        community.getId(), request.getBlock().trim(), request.getFlatNo().trim());
        if (unitExists) {
            throw new ManaCommunityException(
                    "Block " + request.getBlock().trim().toUpperCase() + " Flat " +
                    request.getFlatNo().trim() + " is already registered in this community.",
                    HttpStatus.CONFLICT, "DUPLICATE_UNIT");
        }

        // 2b. Enforce password strength before hashing — also reject passwords
        // derived from the user's own data (email, name, phone, community).
        // Arrays.asList permits nulls; the evaluator skips null/blank tokens.
        PasswordPolicy.validate(request.getPassword(), java.util.Arrays.asList(
                email,
                request.getFullName(),
                request.getPhone(),
                community != null ? community.getName() : null
        ));

        // 3. Only mask/store Aadhaar when explicitly opted in via policy flag; never fabricate VERIFIED or INVALID_ID
        String rawAadhar = request.getAadharNumber() != null ? request.getAadharNumber().trim() : null;
        boolean storeAadhar = govIdStorageEnabled && rawAadhar != null && rawAadhar.length() >= 4;

        // 4. Build and save AppUser
        AppUser user = new AppUser();
        user.setFullName(request.getFullName());
        user.setEmail(email);
        user.setPhone(request.getPhone());
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        user.setDateOfBirth(request.getDateOfBirth());
        user.setGender(request.getGender());
        user.setGovtIdNumber(storeAadhar ? maskAadharNumber(rawAadhar) : null);
        user.setGovtIdType(storeAadhar ? "AADHAAR" : null);
        user.setKycStatus("PENDING");
        user.setRole(ROLE_USER); // All new self-registrations start as USER
        Role userRole;
        if (community != null) {
            final Long resolvedCommunityId = community.getId();
            userRole = roleRepository.findByNameIgnoreCaseAndCommunityId(ROLE_USER, resolvedCommunityId)
                    .orElseGet(() -> roleRepository.save(Role.builder()
                            .name(ROLE_USER)
                            .communityId(resolvedCommunityId)
                            .build()));
        } else {
            userRole = roleRepository.findByNameIgnoreCaseAndCommunityIdIsNull(ROLE_USER)
                    .orElseGet(() -> roleRepository.save(Role.builder()
                            .name(ROLE_USER)
                            .build()));
        }
        user.setRoleEntity(userRole);
        if (user.getUserRoles() == null) {
            user.setUserRoles(new java.util.LinkedHashSet<>());
        }
        user.getUserRoles().add(userRole);
        user.syncRoleString();
        user.setIsActive(true);
        user.rememberRoleCommunity();
        user.setCommunity(community);
        user.setFlatNo(request.getFlatNo());
        user.setBlock(request.getBlock());

        if (community == null) {
            user.setOccupancyStatus("Member");
            user.setResidentType("Non-Resident");
        } else {
            String rawOccupancy = request.getUserType() != null && !request.getUserType().isBlank()
                    ? request.getUserType().trim()
                    : (request.getOccupancyStatus() != null && !request.getOccupancyStatus().isBlank()
                            ? request.getOccupancyStatus().trim() : "Owner");
            String normalizedOccupancy = "Tenant".equalsIgnoreCase(rawOccupancy) ? "Tenant" : "Owner";
            user.setOccupancyStatus(normalizedOccupancy);
            user.setResidentType(request.getResidentType() != null && !request.getResidentType().isBlank()
                    ? request.getResidentType().trim() : "Resident");
        }

        AppUser saved = userRepository.save(user);

        // DPDP Act 2023 s.6 — persist the explicit consent record at registration.
        com.manacommunity.api.privacy.ConsentRecord essentialConsent =
            com.manacommunity.api.privacy.ConsentRecord.builder()
                .userId(saved.getId())
                .consentPurpose("ESSENTIAL")
                .granted(true)
                .collectionPoint("REGISTRATION")
                .noticeVersion(request.getConsentNoticeVersion() != null
                        ? request.getConsentNoticeVersion() : "2026-10-13-v1")
                .build();
        consentRecordRepository.save(essentialConsent);

        auditLog.record(AuditLogService.Action.REGISTER, saved.getId(), saved.getEmail());
        auditService.record(
                com.manacommunity.api.security.AuditAction.USER_CREATED,
                com.manacommunity.api.security.AuditModule.USER_MANAGEMENT,
                "AppUser", String.valueOf(saved.getId()),
                null,
                "role=MEMBER, community=" + (community != null ? community.getId() : "none"));

        notificationService.createNotification(
                saved.getId(),
                com.manacommunity.api.model.NotificationType.SIGNUP_SUCCESS,
                com.manacommunity.api.model.NotificationCategory.GENERAL,
                community != null ? "Welcome to " + community.getName() + "!" : "Welcome to Mana Community!",
                "Your registration is complete. Welcome aboard, " + saved.getFullName() + "!",
                null,
                null,
                null,
                com.manacommunity.api.model.NotificationPriority.NORMAL,
                null,
                community != null ? community.getId() : null
        );

        // Send welcome email — failure is swallowed so it never breaks registration
        try {
            java.util.Map<String, Object> vars = emailSupport.baseVars(saved.getFullName());
            vars.put("communityName", community != null ? community.getName() : "Mana Community");
            vars.put("block", saved.getBlock());
            vars.put("flatNo", saved.getFlatNo());
            vars.put("actionUrl", emailSupport.props().getBaseUrl());
            String html = emailRenderer.render(com.manacommunity.api.email.EmailTemplate.WELCOME, vars);
            emailService.send(new com.manacommunity.api.email.EmailMessage(
                    saved.getEmail(),
                    saved.getFullName(),
                    "Welcome to " + (community != null ? community.getName() : "Mana Community") + "! 🎉",
                    html
            ));
        } catch (Exception ex) {
            log.warn("Welcome email failed for user {} — registration still succeeded: {}", saved.getId(), ex.getMessage());
        }

        String sid = sessionService.startSessionAndReturnId(saved.getId(), saved.getEmail());
        return buildAuthResponse(saved, "Registration successful!", sid);
    }

    @Override
    @Transactional
    public AuthResponse loginUser(LoginRequest request) {
        String identifier = request.getIdentifier() == null ? "" : request.getIdentifier().trim();
        boolean isMobile = identifier.matches("\\d{10}");

        AppUser user;
        if (isMobile) {
            user = userRepository.findByPhone(identifier).orElseThrow(() -> {
                auditLog.record(AuditLogService.Action.LOGIN_FAILED, identifier);
                return new ManaCommunityException(
                        "Mobile number not found. Please check and try again.",
                        HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS");
            });
        } else {
            user = userRepository.findByEmailIgnoreCase(identifier).orElseThrow(() -> {
                auditLog.record(AuditLogService.Action.LOGIN_FAILED, identifier);
                return new ManaCommunityException(
                        "Email address not found. Please check and try again.",
                        HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS");
            });
        }

        // 1. Refuse if the account is currently locked.
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(LocalDateTime.now())) {
            long minutes = Math.max(1, Duration.between(LocalDateTime.now(), user.getLockedUntil()).toMinutes() + 1);
            auditLog.record(AuditLogService.Action.LOGIN_LOCKED, user.getId(), user.getEmail());
            throw new ManaCommunityException(
                    "Account locked due to too many failed attempts. Try again in " + minutes + " minute(s).",
                    HttpStatus.LOCKED, "ACCOUNT_LOCKED");
        }

        // 2. Wrong password → count the failure and possibly lock.
        String plainPassword = resolvePassword(request);
        if (!passwordEncoder.matches(plainPassword, user.getPasswordHash())) {
            registerFailedAttempt(user);
            String wrongPwMsg = isMobile
                    ? "Incorrect password for this mobile number."
                    : "Incorrect password for this email address.";
            throw new ManaCommunityException(wrongPwMsg, HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS");
        }

        // 3. Success → clear any prior failures and issue tokens.
        if (user.getFailedLoginAttempts() != 0 || user.getLockedUntil() != null) {
            user.setFailedLoginAttempts(0);
            user.setLockedUntil(null);
            userRepository.save(user);
        }
        auditLog.record(AuditLogService.Action.LOGIN_SUCCESS, user.getId(), user.getEmail());
        String sid = sessionService.startSessionAndReturnId(user.getId(), user.getEmail());
        return buildAuthResponse(user, "Login successful!", sid);
    }

    /**
     * Resolves the plaintext password for verification.
     * Prioritizes client-side encrypted password via RSA-OAEP; falls back to raw password
     * to ensure automated tests and legacy clients continue to work seamlessly.
     */
    private String resolvePassword(LoginRequest request) {
        if (request.getEncryptedPassword() != null && !request.getEncryptedPassword().isBlank()) {
            return rsaKeyService.decryptPassword(request.getEncryptedPassword());
        }
        if (request.getPassword() != null && !request.getPassword().isBlank()) {
            return request.getPassword();
        }
        throw new ManaCommunityException("Password is required.", HttpStatus.BAD_REQUEST, "INVALID_CREDENTIALS");
    }

    /** Increments the failure counter and locks the account once the role's threshold is hit. */
    private void registerFailedAttempt(AppUser user) {
        int attempts = (user.getFailedLoginAttempts() == null ? 0 : user.getFailedLoginAttempts()) + 1;
        user.setFailedLoginAttempts(attempts);
        int max = isAdmin(user) ? MAX_ATTEMPTS_ADMIN : MAX_ATTEMPTS_USER;
        if (attempts >= max) {
            user.setLockedUntil(LocalDateTime.now().plus(LOCK_DURATION));
            user.setFailedLoginAttempts(0); // reset the counter for the next window
            userRepository.save(user);
            auditLog.record(AuditLogService.Action.ACCOUNT_LOCKED, user.getId(), user.getEmail());
        } else {
            userRepository.save(user);
            auditLog.record(AuditLogService.Action.LOGIN_FAILED, user.getId(), user.getEmail());
        }
    }

    private boolean isAdmin(AppUser user) {
        return user.hasAnyRole(ADMIN_ROLES);
    }

    @Override
    @Transactional
    public AuthResponse refreshToken(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()
                || !jwtTokenProvider.validateToken(refreshToken)
                || !jwtTokenProvider.isRefreshToken(refreshToken)) {
            auditLog.record(AuditLogService.Action.TOKEN_REFRESH_FAILED, (String) null);
            throw new ManaCommunityException("Session expired. Please log in again.",
                    HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN");
        }

        String refreshJti = jwtTokenProvider.getJti(refreshToken);
        if (refreshJti != null && !refreshJti.isBlank() && tokenBlacklistService.isBlacklisted(refreshJti)) {
            Long attemptedUserId = jwtTokenProvider.getUserId(refreshToken);
            auditLog.record(AuditLogService.Action.TOKEN_REFRESH_FAILED, attemptedUserId, null);
            revokeUserSessionsOnReplay(attemptedUserId);
            throw new ManaCommunityException("Refresh token has already been used or revoked. Please log in again.",
                    HttpStatus.UNAUTHORIZED, "REFRESH_TOKEN_REUSED");
        }

        String sid = jwtTokenProvider.getSessionId(refreshToken);
        if (sid != null && !sid.isBlank() && tokenBlacklistService.isSessionRevoked(sid)) {
            Long attemptedUserId = jwtTokenProvider.getUserId(refreshToken);
            auditLog.record(AuditLogService.Action.TOKEN_REFRESH_FAILED, attemptedUserId, null);
            throw new ManaCommunityException("Session has been revoked. Please log in again.",
                    HttpStatus.UNAUTHORIZED, "SESSION_REVOKED");
        }

        Long userId = jwtTokenProvider.getUserId(refreshToken);
        AppUser user = (userId == null) ? null : userRepository.findById(userId).orElse(null);
        if (user == null || Boolean.FALSE.equals(user.getIsActive())) {
            auditLog.record(AuditLogService.Action.TOKEN_REFRESH_FAILED, userId, user == null ? null : user.getEmail());
            throw new ManaCommunityException("Session is no longer valid. Please log in again.",
                    HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN");
        }
        if (user.getTokenInvalidatedBefore() != null
                && jwtTokenProvider.isIssuedBefore(refreshToken, user.getTokenInvalidatedBefore())) {
            auditLog.record(AuditLogService.Action.TOKEN_REFRESH_FAILED, user.getId(), user.getEmail());
            throw new ManaCommunityException("Session invalidated due to password change. Please log in again.",
                    HttpStatus.UNAUTHORIZED, "TOKEN_INVALIDATED");
        }

        // Single-use rotation: blacklist the consumed refresh token before issuing a replacement pair.
        if (refreshJti != null && !refreshJti.isBlank()) {
            tokenBlacklistService.blacklist(refreshJti, jwtTokenProvider.getExpiryMs(refreshToken));
        }

        auditLog.record(AuditLogService.Action.TOKEN_REFRESH, user.getId(), user.getEmail());
        // Rotation: issue a brand-new access + refresh pair on every refresh, bound to the same session.
        return buildAuthResponse(user, "Token refreshed.", sid);
    }

    /** Breach containment: when a previously rotated refresh token is replayed, revoke all active user sessions. */
    private void revokeUserSessionsOnReplay(Long userId) {
        if (userId == null) {
            return;
        }
        try {
            sessionService.endSession(userId);
            userRepository.findById(userId).ifPresent(user -> {
                user.setTokenInvalidatedBefore(LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS));
                userRepository.save(user);
            });
        } catch (Exception ex) {
            log.warn("Failed to revoke sessions on refresh token reuse for userId={}: {}", userId, ex.getMessage());
        }
    }

    @Override
    public void logout(Long userId, String email, String accessToken) {
        logout(userId, email, accessToken, null);
    }

    @Override
    public void logout(Long userId, String email, String accessToken, String refreshToken) {
        // Blacklist both the access token and any active refresh token so neither can be reused
        // after logout. Entries auto-expire when each token's own expiry is reached.
        blacklistTokenSilently(userId, accessToken);
        blacklistTokenSilently(userId, refreshToken);
        auditLog.record(AuditLogService.Action.LOGOUT, userId, email);
        sessionService.endSession(userId);
    }

    private void blacklistTokenSilently(Long userId, String token) {
        if (token == null || token.isBlank()) {
            return;
        }
        try {
            String jti = jwtTokenProvider.getJti(token);
            if (jti != null && !jti.isBlank()) {
                long expiryMs = jwtTokenProvider.getExpiryMs(token);
                tokenBlacklistService.blacklist(jti, expiryMs);
            }
        } catch (Exception ex) {
            // Do not fail logout if the token is already expired or malformed.
            log.warn("Could not blacklist token on logout for userId={}: {}", userId, ex.getMessage());
        }
    }

    /** Builds the standard auth payload with a fresh access + refresh token pair. */
    private AuthResponse buildAuthResponse(AppUser user, String message) {
        return buildAuthResponse(user, message, null);
    }

    /** Society-internal permissions withheld from unlinked standalone users (communityId == null). */
    private static final java.util.Set<String> SOCIETY_ONLY_PERMISSIONS = java.util.Set.of(
            "View Visitors",
            "View Amenities",
            "View Notices",
            "View Tickets",
            "View Polls",
            "Vote Poll",
            "View Feed",
            "Comment on Post"
    );

    private AuthResponse buildAuthResponse(AppUser user, String message, String sessionId) {
        java.util.List<String> rolesList = (user.getRole() == null || user.getRole().isBlank())
                ? java.util.Collections.emptyList()
                : java.util.Arrays.stream(user.getRole().split(","))
                        .map(String::trim)
                        .filter(s -> !s.isEmpty())
                        .distinct()
                        .toList();

        Long defaultCommunityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        if (defaultCommunityId == null && communityMembershipService != null) {
            defaultCommunityId = communityMembershipService.resolveDefaultCommunityId(user);
        }

        java.util.List<String> permissions = (rolePermissionService != null)
                ? rolePermissionService.getEffectivePermissionsForUser(user)
                : java.util.Collections.emptyList();
        if (defaultCommunityId == null && !user.hasRole(ROLE_SUPER_ADMIN) && !permissions.isEmpty()) {
            permissions = permissions.stream()
                    .filter(p -> !SOCIETY_ONLY_PERMISSIONS.contains(p))
                    .toList();
        }
        var unit = (communityMembershipService != null && defaultCommunityId != null)
                ? communityMembershipService.resolveDefaultUnitContext(user, defaultCommunityId)
                : null;
        Long towerId = unit != null
                ? unit.towerId()
                : com.manacommunity.api.security.CommunityMembershipService.computeTowerId(
                        defaultCommunityId,
                        (user.getTower() != null && !user.getTower().isBlank()) ? user.getTower() : user.getBlock());
        Long flatId = unit != null ? unit.flatId() : null;
        String towerName = unit != null && unit.towerBlock() != null ? unit.towerBlock() : user.getTower();
        String flatNumber = unit != null && unit.flatNumber() != null ? unit.flatNumber() : user.getFlatNo();

        boolean hasSid = sessionId != null && !sessionId.isBlank();
        String token = hasSid
                ? jwtTokenProvider.generateTokenForContext(
                        user, defaultCommunityId, towerId, flatId, rolesList, permissions, sessionId)
                : jwtTokenProvider.generateTokenForContext(
                        user, defaultCommunityId, towerId, flatId, rolesList, permissions);

        AuthResponse response = new AuthResponse(
                String.valueOf(user.getId()),
                message,
                token,
                user.getFullName(),
                user.getEmail(),
                user.getRole(),
                defaultCommunityId,
                user.getDateOfBirth()
        );
        response.setTowerId(towerId);
        response.setFlatId(flatId);
        response.setTower(towerName);
        response.setBlock(user.getBlock());
        response.setFlatNo(flatNumber);
        response.setRoles(rolesList);
        response.setPermissions(permissions);
        response.setRefreshToken(hasSid
                ? jwtTokenProvider.generateRefreshTokenForContext(
                        user, defaultCommunityId, towerId, flatId, rolesList, sessionId)
                : jwtTokenProvider.generateRefreshTokenForContext(
                        user, defaultCommunityId, towerId, flatId, rolesList));
        
        java.util.List<String> enabledModules;
        if (user.getCommunity() != null) {
            enabledModules = communityModuleService.getEnabledModuleKeys(user.getCommunity().getId());
        } else if (user.hasRole(ROLE_SUPER_ADMIN)) {
            enabledModules = com.manacommunity.api.constants.ModuleConstants.ALL_MODULES.stream()
                    .map(com.manacommunity.api.constants.ModuleConstants.ModuleDef::key)
                    .toList();
        } else {
            enabledModules = java.util.Collections.emptyList();
        }
        response.setEnabledModules(enabledModules);
        response.setOccupancyStatus(user.getOccupancyStatus());
        response.setUserType(user.getOccupancyStatus() != null
                ? user.getOccupancyStatus()
                : (defaultCommunityId == null ? "Member" : "Owner"));
        response.setResidentType(user.getResidentType());
        
        return response;
    }

    @Override
    public boolean submitKyc(Long userId, KycRequest req) {
        AppUser user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User", userId));

        if (req.getConsentGiven() == null || !req.getConsentGiven())
            throw new ManaCommunityException("KYC consent is required to proceed.",
                    org.springframework.http.HttpStatus.BAD_REQUEST, "KYC_CONSENT_MISSING");

        if (!govIdStorageEnabled && req.getGovtIdType() == KycRequest.GovtIdType.AADHAAR) {
            throw new ManaCommunityException(
                    "Aadhaar and PAN storage is disabled by platform policy.",
                    org.springframework.http.HttpStatus.FORBIDDEN,
                    "GOV_ID_STORAGE_DISABLED");
        }

        user.setGovtIdType(req.getGovtIdType().name());
        user.setGovtIdNumber(fieldEncryptionService.encrypt(req.getGovtIdNumber()));
        user.setKycStatus("PENDING");
        userRepository.save(user);
        return true;
    }

    @Override
    @Transactional
    public void sendPasswordResetOtp(String rawEmail) {
        if (rawEmail == null || rawEmail.trim().isEmpty()) {
            throw new ManaCommunityException("Email address is required", HttpStatus.BAD_REQUEST, "INVALID_EMAIL");
        }
        String email = rawEmail.trim().toLowerCase();
        userRepository.findByEmailIgnoreCase(email).ifPresent(user -> {
            if (Boolean.TRUE.equals(user.getIsActive())) {
                com.manacommunity.api.dto.otp.OtpResponse otpResp = otpService.send(user.getEmail(), user.getFullName());
                if (!otpResp.success()) {
                    log.warn("Failed to send password reset OTP to userId={}", user.getId());
                }
            } else {
                log.warn("Password reset requested for inactive account userId={}", user.getId());
            }
        });
    }

    @Override
    @Transactional
    public void resetPassword(ResetPasswordRequest req) {
        if (req.getEmail() == null || req.getEmail().trim().isEmpty()) {
            throw new ManaCommunityException("Email address is required", HttpStatus.BAD_REQUEST, "INVALID_EMAIL");
        }
        String email = req.getEmail().trim().toLowerCase();
        AppUser user = userRepository.findByEmailIgnoreCase(email).orElseThrow(() ->
                new ManaCommunityException("No account found with email address: " + email,
                        HttpStatus.NOT_FOUND, "USER_NOT_FOUND"));

        if (Boolean.FALSE.equals(user.getIsActive())) {
            throw new ManaCommunityException("This account has been deactivated. Please contact support.",
                    HttpStatus.FORBIDDEN, "ACCOUNT_INACTIVE");
        }

        // Verify the submitted OTP code
        com.manacommunity.api.dto.otp.OtpResponse verifyResp = otpService.verify(email, req.getOtpCode());
        if (!verifyResp.success() || !verifyResp.verified()) {
            throw new ManaCommunityException(
                    verifyResp.message() != null ? verifyResp.message() : "Invalid or expired verification code.",
                    HttpStatus.BAD_REQUEST, "INVALID_OTP");
        }

        // Validate password strength against policy and user personal tokens
        PasswordPolicy.validate(req.getNewPassword(), java.util.Arrays.asList(
                user.getEmail(),
                user.getFullName(),
                user.getPhone(),
                user.getCommunity() != null ? user.getCommunity().getName() : null
        ));

        // Update password, clear lockout / failure attempts, and revoke all prior JWTs
        user.setPasswordHash(passwordEncoder.encode(req.getNewPassword()));
        user.setFailedLoginAttempts(0);
        user.setLockedUntil(null);
        user.setTokenInvalidatedBefore(LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS));
        userRepository.save(user);

        // Security hardening: Invalidate all active sessions across devices
        sessionService.endSession(user.getId());

        auditLog.record(AuditLogService.Action.PASSWORD_CHANGED, user.getId(), user.getEmail());
        auditService.record(
                com.manacommunity.api.security.AuditAction.USER_UPDATED,
                com.manacommunity.api.security.AuditModule.USER_MANAGEMENT,
                "AppUser", String.valueOf(user.getId()),
                null,
                "Password reset via OTP verification");

        notificationService.createNotification(
                user.getId(),
                com.manacommunity.api.model.NotificationType.PASSWORD_RESET,
                com.manacommunity.api.model.NotificationCategory.GENERAL,
                "Password Reset Successful",
                "Your password has been reset successfully. If you did not request this change, please contact support immediately.",
                null,
                null,
                null,
                com.manacommunity.api.model.NotificationPriority.HIGH,
                null,
                user.getCommunity() != null ? user.getCommunity().getId() : null
        );
    }

    @Override
    @Transactional
    public void changePassword(Long userId, com.manacommunity.api.user.dto.ChangePasswordRequest req) {
        if (userId == null) {
            throw new ManaCommunityException("User ID is required", HttpStatus.BAD_REQUEST, "INVALID_USER_ID");
        }
        AppUser user = userRepository.findById(userId).orElseThrow(() ->
                new ResourceNotFoundException("User", userId));

        if (Boolean.FALSE.equals(user.getIsActive())) {
            throw new ManaCommunityException("This account has been deactivated. Please contact support.",
                    HttpStatus.FORBIDDEN, "ACCOUNT_INACTIVE");
        }

        if (req.getCurrentPassword() == null || req.getCurrentPassword().isBlank()) {
            throw new InvalidInputException("Current password is required.");
        }

        if (!passwordEncoder.matches(req.getCurrentPassword(), user.getPasswordHash())) {
            throw new InvalidInputException("Current password does not match.");
        }

        if (req.getConfirmPassword() != null && !req.getConfirmPassword().isBlank()
                && !req.getConfirmPassword().equals(req.getNewPassword())) {
            throw new InvalidInputException("New password and confirm password do not match.");
        }

        PasswordPolicy.validate(req.getNewPassword(), java.util.Arrays.asList(
                user.getEmail(),
                user.getFullName(),
                user.getPhone(),
                user.getCommunity() != null ? user.getCommunity().getName() : null
        ));

        user.setPasswordHash(passwordEncoder.encode(req.getNewPassword()));
        user.setFailedLoginAttempts(0);
        user.setLockedUntil(null);
        user.setTokenInvalidatedBefore(LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS));
        userRepository.save(user);

        sessionService.endSession(user.getId());

        auditLog.record(AuditLogService.Action.PASSWORD_CHANGED, user.getId(), user.getEmail());
        auditService.record(
                com.manacommunity.api.security.AuditAction.USER_UPDATED,
                com.manacommunity.api.security.AuditModule.USER_MANAGEMENT,
                "AppUser", String.valueOf(user.getId()),
                null,
                "Password changed by user");
    }

    @Override
    @Transactional
    public void changePassword(Long userId, com.manacommunity.api.user.dto.ChangePasswordRequest req,
                               String accessToken, String refreshToken) {
        changePassword(userId, req);
        blacklistTokenSilently(userId, accessToken);
        blacklistTokenSilently(userId, refreshToken);
    }

    private String maskAadharNumber(String aadhar) {
        if (aadhar == null || aadhar.length() < 4)
            return "INVALID_ID";
        return "XXXX-XXXX-" + aadhar.substring(aadhar.length() - 4);
    }
}
