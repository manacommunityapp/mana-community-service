package com.manacommunity.api.payment.service;

import com.manacommunity.api.payment.dto.SetupMandateRequest;
import com.manacommunity.api.payment.entity.BankMandate;
import com.manacommunity.api.payment.repository.BankMandateRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.Optional;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AutoDebitService {

    private final BankMandateRepository mandateRepository;

    private static final List<String> CURRENT_STATUSES = List.of("ACTIVE", "PENDING_VERIFICATION");

    public Optional<BankMandate> getMandate(AppUser user) {
        return mandateRepository.findFirstByUserIdAndStatusInOrderByCreatedAtDesc(user.getId(), CURRENT_STATUSES);
    }

    public BankMandate setupMandate(SetupMandateRequest req, AppUser user) {
        mandateRepository.findFirstByUserIdAndStatusInOrderByCreatedAtDesc(user.getId(), CURRENT_STATUSES)
                .ifPresent(existing -> {
                    existing.setStatus("CANCELLED");
                    mandateRepository.save(existing);
                });
        BankMandate mandate = BankMandate.builder()
                .user(user)
                .community(user.getCommunity())
                .bankName(req.getBankName())
                .accountNumber(req.getAccountNumber())
                .ifsc(req.getIfsc())
                .accountHolderName(req.getAccountHolderName())
                .monthlyAmount(req.getMonthlyAmount())
                .mandateRef("MND-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                // This local record has no bank/provider authorization yet.
                .status("PENDING_VERIFICATION")
                .build();
        return mandateRepository.save(mandate);
    }

    public void cancelMandate(AppUser user) {
        mandateRepository.findFirstByUserIdAndStatusInOrderByCreatedAtDesc(user.getId(), CURRENT_STATUSES)
                .ifPresent(mandate -> {
                    mandate.setStatus("CANCELLED");
                    mandateRepository.save(mandate);
                });
    }
}
