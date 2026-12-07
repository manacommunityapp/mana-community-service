package com.manacommunity.api.iot.edge.service;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.finance.wallet.service.CommunityWalletService;
import com.manacommunity.api.iot.edge.entity.PrepaidMeterAccount;
import com.manacommunity.api.iot.edge.repository.PrepaidMeterAccountRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

/** A resident sees their own flat's prepaid meter and tops it up from their advance wallet. */
@Service
@RequiredArgsConstructor
public class ResidentMeterService {

    static final BigDecimal LARGEST_TOP_UP = new BigDecimal("50000");

    private final PrepaidMeterAccountRepository meters;
    private final PrepaidMeterDeductionService deductions;
    private final CommunityWalletService wallet;

    public record MeterView(Long meterId, String unitNumber, BigDecimal balance, BigDecimal lowBalanceThreshold,
                            BigDecimal ratePerUnit, BigDecimal totalConsumed, boolean lowBalance, boolean disconnected,
                            BigDecimal walletBalance) {
    }

    @Transactional(readOnly = true)
    public List<MeterView> mine(AppUser resident) {
        Long communityId = communityOf(resident);
        String flat = flatOf(resident);
        BigDecimal advance = wallet.getBalance(resident.getId(), communityId);
        return meters.findByCommunityId(communityId).stream()
                .filter(m -> Boolean.TRUE.equals(m.getActive()) && sameFlat(m, flat))
                .map(m -> view(m, advance))
                .toList();
    }

    /** Moves money from the resident's wallet onto the meter, or neither: both happen in one transaction. */
    @Transactional
    public MeterView rechargeFromWallet(AppUser resident, Long meterId, BigDecimal amount) {
        Long communityId = communityOf(resident);
        if (amount == null || amount.signum() <= 0) {
            throw new InvalidInputException("Enter an amount above zero.");
        }
        if (amount.compareTo(LARGEST_TOP_UP) > 0) {
            throw new InvalidInputException("One top-up can be at most ₹" + LARGEST_TOP_UP.toPlainString() + ".");
        }
        PrepaidMeterAccount account = meters.findByMeterIdForUpdate(meterId)
                .filter(m -> communityId.equals(m.getCommunityId()) && sameFlat(m, flatOf(resident)))
                .orElseThrow(() -> new UnauthorizedActionException("That meter is not on your flat"));
        wallet.payMeterRecharge(resident.getId(), communityId, meterId, amount);
        PrepaidMeterAccount recharged = deductions.rechargeAccount(account.getMeterId(), amount);
        return view(recharged, wallet.getBalance(resident.getId(), communityId));
    }

    private static MeterView view(PrepaidMeterAccount m, BigDecimal advance) {
        boolean low = m.getBalance().compareTo(m.getLowBalanceThreshold()) <= 0;
        return new MeterView(m.getMeterId(), m.getUnitNumber(), m.getBalance(), m.getLowBalanceThreshold(), m.getRatePerUnit(),
                m.getTotalConsumed(), low, Boolean.TRUE.equals(m.getIsDisconnected()), advance);
    }

    static boolean sameFlat(PrepaidMeterAccount meter, String flat) {
        return meter.getUnitNumber() != null && !flat.isEmpty() && meter.getUnitNumber().trim().equalsIgnoreCase(flat);
    }

    private static String flatOf(AppUser resident) {
        return resident.getFlatNo() == null ? "" : resident.getFlatNo().trim();
    }

    private static Long communityOf(AppUser resident) {
        if (resident.getCommunity() == null) {
            throw new UnauthorizedActionException("You are not linked to a community");
        }
        return resident.getCommunity().getId();
    }
}
