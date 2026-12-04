package com.manacommunity.api.user.service;

import com.manacommunity.api.user.dto.AuthResponse;
import com.manacommunity.api.user.dto.ChangePasswordRequest;
import com.manacommunity.api.user.dto.KycRequest;
import com.manacommunity.api.user.dto.LoginRequest;
import com.manacommunity.api.user.dto.RegisterRequest;
import com.manacommunity.api.user.dto.ResetPasswordRequest;

public interface AuthService {
    AuthResponse registerUser(RegisterRequest request) throws Exception;
    AuthResponse loginUser(LoginRequest request) throws Exception;

    /** Exchanges a valid refresh token for a fresh access + refresh token pair (rotation). */
    AuthResponse refreshToken(String refreshToken);

    /**
     * Blacklists the given access token and records a logout audit entry.
     * The token remains cryptographically valid until expiry but will be rejected
     * by {@code JwtAuthenticationFilter} once added to the blacklist.
     */
    void logout(Long userId, String email, String accessToken);

    /**
     * Blacklists both the access token and any active refresh token, then records a logout audit entry.
     */
    default void logout(Long userId, String email, String accessToken, String refreshToken) {
        logout(userId, email, accessToken);
    }

    boolean submitKyc(Long userId, KycRequest req);

    /** Sends a 6-digit OTP verification code to the supplied email address to verify it before signup. */
    void sendSignupOtp(String email, String phone);

    /** Verifies the signup OTP code while checking that email and phone do not already exist. */
    void verifySignupOtp(String email, String phone, String code);

    /** Sends a 6-digit OTP verification code to the user''s registered email address for password reset. */
    void sendPasswordResetOtp(String email);

    /** Verifies OTP, checks password strength against policy, and updates the user''s password. */
    void resetPassword(ResetPasswordRequest req);

    /** Verifies current password, validates new password strength, and updates the user's password. */
    void changePassword(Long userId, ChangePasswordRequest req);

    /** Changes the password and immediately blacklists the caller's active tokens. */
    default void changePassword(Long userId, ChangePasswordRequest req, String accessToken, String refreshToken) {
        changePassword(userId, req);
    }
}
