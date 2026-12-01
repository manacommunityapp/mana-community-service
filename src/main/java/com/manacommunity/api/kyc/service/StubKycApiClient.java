package com.manacommunity.api.kyc.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * Fail-closed KYC provider used until an Aadhaar authority client is configured.
 */
@Slf4j
@Component
public class StubKycApiClient implements KycApiClient {

    @Override
    public String initiateAadhaarOtp(String aadhaarHash) {
        log.error("Aadhaar verification is unavailable: no authority client is configured");
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Aadhaar verification is currently unavailable.");
    }

    @Override
    public boolean verifyAadhaarOtp(String externalRef, String otp) {
        log.error("Aadhaar verification is unavailable: no authority client is configured");
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Aadhaar verification is currently unavailable.");
    }
}
