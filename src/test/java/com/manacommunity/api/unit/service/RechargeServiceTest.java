package com.manacommunity.api.unit.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.finance.controller.RechargeController.RechargeInitiateRequest;
import com.manacommunity.api.finance.controller.RechargeController.RechargeResponse;
import com.manacommunity.api.finance.entity.RechargeTransaction;
import com.manacommunity.api.finance.repository.RechargeTransactionRepository;
import com.manacommunity.api.finance.service.RechargeService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RechargeServiceTest {

    @Mock
    private RechargeTransactionRepository rechargeRepository;

    @InjectMocks
    private RechargeService rechargeService;

    private AppUser resident;

    @BeforeEach
    void setUp() {
        Community community = new Community();
        community.setId(1L);
        resident = new AppUser();
        resident.setId(55L);
        resident.setCommunity(community);
    }

    @Test
    void testInitiateVerifyAndHistoryPersistence() {
        when(rechargeRepository.save(any(RechargeTransaction.class))).thenAnswer(i -> i.getArgument(0));

        RechargeInitiateRequest req = new RechargeInitiateRequest(
            "9876543210", "JIO", "All India", "JIO-239", 239.0, "PREPAID"
        );
        RechargeResponse initResp = rechargeService.initiateRecharge(resident, req);

        assertEquals("PENDING", initResp.getStatus());
        assertEquals(239.0, initResp.getAmount());
        assertTrue(initResp.getTransactionId().startsWith("MANA-RCH-"));
        verify(rechargeRepository, times(1)).save(any(RechargeTransaction.class));

        RechargeTransaction persisted = RechargeTransaction.builder()
            .transactionId(initResp.getTransactionId())
            .userId(55L)
            .communityId(1L)
            .mobileNumber("9876543210")
            .operatorId("JIO")
            .planId("JIO-239")
            .planDescription("Standard daily data pack")
            .amount(BigDecimal.valueOf(239))
            .status("PENDING")
            .build();

        when(rechargeRepository.findByTransactionIdAndUserId(initResp.getTransactionId(), 55L))
            .thenReturn(Optional.of(persisted));

        RechargeResponse verified = rechargeService.verifyRechargePayment(
            resident, initResp.getTransactionId(), "UPI-REF-99", true
        );
        assertEquals("SUCCESS", verified.getStatus());
        assertEquals("UPI-REF-99", verified.getPaymentReference());
        assertNotNull(verified.getOperatorReference());

        when(rechargeRepository.findByUserIdOrderByCreatedAtDesc(55L)).thenReturn(List.of(persisted));
        List<RechargeResponse> history = rechargeService.getHistory(resident);
        assertEquals(1, history.size());
        assertEquals("SUCCESS", history.get(0).getStatus());
    }

    @Test
    void testVerifyRejectsOtherUserTransaction() {
        when(rechargeRepository.findByTransactionIdAndUserId("MANA-RCH-OTHER", 55L))
            .thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () ->
            rechargeService.verifyRechargePayment(resident, "MANA-RCH-OTHER", "REF-1", true));
    }
}
