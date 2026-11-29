package com.manacommunity.api.staff.scheduler;

import com.manacommunity.api.staff.entity.ReplacementOffer;
import com.manacommunity.api.staff.repository.ReplacementOfferRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.List;

@Component
@RequiredArgsConstructor
public class ReplacementEscalationScheduler {

    private final ReplacementOfferRepository offerRepository;

    @Scheduled(cron = "0 */30 * * * *")
    @Transactional
    public void escalateExpiredOffers() {
        LocalDateTime cutoff = LocalDateTime.now().minusHours(4);
        List<ReplacementOffer> expired = offerRepository.findExpiredPendingOffers(cutoff);
        for (ReplacementOffer offer : expired) {
            offer.setStatus("ESCALATED_TO_VENDOR");
            offer.setEscalatedAt(LocalDateTime.now());
            offerRepository.save(offer);
        }
    }
}
