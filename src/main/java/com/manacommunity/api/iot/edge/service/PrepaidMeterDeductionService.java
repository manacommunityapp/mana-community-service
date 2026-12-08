package com.manacommunity.api.iot.edge.service;

import com.manacommunity.api.iot.edge.entity.PrepaidMeterAccount;
import com.manacommunity.api.iot.edge.repository.PrepaidMeterAccountRepository;
import com.manacommunity.api.model.NotificationCategory;
import com.manacommunity.api.model.NotificationPriority;
import com.manacommunity.api.model.NotificationType;
import com.manacommunity.api.model.ReferenceType;
import com.manacommunity.api.notification.orchestrator.NotificationDtos;
import com.manacommunity.api.notification.orchestrator.NotificationEnums;
import com.manacommunity.api.notification.orchestrator.UnifiedNotificationService;
import com.manacommunity.api.service.NotificationManagementService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.platform.websocket.IoTAlertsRedisPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.retry.annotation.Backoff;
import org.springframework.retry.annotation.Retryable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
public class PrepaidMeterDeductionService {

    private final PrepaidMeterAccountRepository accountRepository;

    @Autowired(required = false)
    private IoTAlertsRedisPublisher iotAlertsRedisPublisher;

    @Autowired(required = false)
    private AppUserRepository userRepository;

    @Autowired(required = false)
    private NotificationManagementService notificationManagementService;

    @Autowired(required = false)
    private UnifiedNotificationService unifiedNotificationService;

    private static final int MAX_RETRIES = 3;

    @Transactional
    public PrepaidMeterAccount switchTariffSource(Long meterId, String tariffSource) {
        if (!"GRID".equalsIgnoreCase(tariffSource) && !"DG_BACKUP".equalsIgnoreCase(tariffSource)) {
            throw new IllegalArgumentException("Unsupported tariff source: " + tariffSource);
        }
        PrepaidMeterAccount account = accountRepository.findByMeterIdForUpdate(meterId)
                .orElseThrow(() -> new IllegalArgumentException("No prepaid account for meter: " + meterId));
        account.setActiveTariffSource(tariffSource.toUpperCase(java.util.Locale.ROOT));
        return accountRepository.save(account);
    }

    @Transactional
    @Retryable(retryFor = ObjectOptimisticLockingFailureException.class,
               maxAttempts = MAX_RETRIES,
               backoff = @Backoff(delay = 50, multiplier = 2))
    public DeductionResult processTelemetryReading(Long meterId, long sequenceNumber,
                                                    BigDecimal deltaConsumption, Instant readingTimestamp) {
        return processTelemetryReading(meterId, sequenceNumber, deltaConsumption, readingTimestamp, null);
    }

    @Transactional
    @Retryable(retryFor = ObjectOptimisticLockingFailureException.class,
               maxAttempts = MAX_RETRIES,
               backoff = @Backoff(delay = 50, multiplier = 2))
    public DeductionResult processTelemetryReading(Long meterId, long sequenceNumber,
                                                    BigDecimal deltaConsumption, Instant readingTimestamp,
                                                    String overrideTariffSource) {
        PrepaidMeterAccount account = accountRepository.findByMeterIdForUpdate(meterId)
                .orElseThrow(() -> new IllegalArgumentException("No prepaid account for meter: " + meterId));

        if (!account.getActive()) {
            return new DeductionResult(meterId, false, "Account inactive", BigDecimal.ZERO, account.getBalance());
        }

        if (sequenceNumber <= account.getLastSequenceNumber()) {
            log.debug("Out-of-order packet for meter {}: seq {} <= last {}", meterId, sequenceNumber, account.getLastSequenceNumber());
            return new DeductionResult(meterId, false, "Duplicate/out-of-order packet (seq " + sequenceNumber + ")",
                    BigDecimal.ZERO, account.getBalance());
        }

        if (deltaConsumption.compareTo(BigDecimal.ZERO) <= 0) {
            account.setLastSequenceNumber(sequenceNumber);
            accountRepository.save(account);
            return new DeductionResult(meterId, true, "Zero consumption", BigDecimal.ZERO, account.getBalance());
        }

        String effectiveSource = overrideTariffSource != null && !overrideTariffSource.isBlank()
                ? overrideTariffSource.toUpperCase(java.util.Locale.ROOT)
                : (account.getActiveTariffSource() != null ? account.getActiveTariffSource() : "GRID");
        BigDecimal applicableRate = "DG_BACKUP".equals(effectiveSource) && account.getDgRatePerUnit() != null
                ? account.getDgRatePerUnit()
                : account.getRatePerUnit();

        BigDecimal cost = deltaConsumption.multiply(applicableRate).setScale(4, RoundingMode.HALF_UP);
        BigDecimal newBalance = account.getBalance().subtract(cost);

        account.setBalance(newBalance);
        account.setLastSequenceNumber(sequenceNumber);
        account.setTotalConsumed(account.getTotalConsumed().add(deltaConsumption));
        account.setLastDeductionAt(Instant.now());

        boolean lowBalanceTriggered = false;
        if (newBalance.compareTo(account.getLowBalanceThreshold()) <= 0 && !account.getLowBalanceAlertSent()) {
            account.setLowBalanceAlertSent(true);
            lowBalanceTriggered = true;
            log.warn("Low balance alert for meter {}: balance={}, threshold={}", meterId, newBalance, account.getLowBalanceThreshold());
        }

        boolean disconnectTriggered = false;
        if (newBalance.compareTo(BigDecimal.ZERO) <= 0 && !account.getIsDisconnected()) {
            account.setIsDisconnected(true);
            disconnectTriggered = true;
            log.warn("Balance exhausted for meter {}: disconnecting supply", meterId);
        }

        accountRepository.save(account);

        if (disconnectTriggered) {
            dispatchMeterRelayCommand(account, "DISCONNECT_RELAY", "Prepaid balance exhausted");
            notifyFlatResidents(account,
                    "Prepaid Meter Disconnected",
                    "Prepaid meter for unit " + account.getUnitNumber()
                            + " has been disconnected (balance ₹" + newBalance.setScale(2, RoundingMode.HALF_UP)
                            + "). Please recharge to restore supply.",
                    true);
        } else if (lowBalanceTriggered) {
            dispatchMeterRelayCommand(account, "LOW_BALANCE_WARNING", "Balance below threshold");
            notifyFlatResidents(account,
                    "Low Prepaid Meter Balance",
                    "Prepaid meter balance for unit " + account.getUnitNumber()
                            + " is ₹" + newBalance.setScale(2, RoundingMode.HALF_UP)
                            + " (below threshold ₹" + account.getLowBalanceThreshold() + "). Please top up soon.",
                    false);
        }

        String message = "Deducted " + cost + " for " + deltaConsumption + " units";
        if (lowBalanceTriggered) message += " [LOW BALANCE ALERT]";
        if (disconnectTriggered) message += " [DISCONNECTED]";

        return new DeductionResult(meterId, true, message, cost, newBalance,
                lowBalanceTriggered, disconnectTriggered);
    }

    @Transactional
    public PrepaidMeterAccount rechargeAccount(Long meterId, BigDecimal amount) {
        PrepaidMeterAccount account = accountRepository.findByMeterId(meterId)
                .orElseThrow(() -> new IllegalArgumentException("No prepaid account for meter: " + meterId));

        boolean wasDisconnected = Boolean.TRUE.equals(account.getIsDisconnected());
        account.setBalance(account.getBalance().add(amount));

        if (account.getBalance().compareTo(account.getLowBalanceThreshold()) > 0) {
            account.setLowBalanceAlertSent(false);
        }
        if (account.getBalance().compareTo(BigDecimal.ZERO) > 0) {
            account.setIsDisconnected(false);
        }

        PrepaidMeterAccount saved = accountRepository.save(account);
        if (wasDisconnected && !Boolean.TRUE.equals(saved.getIsDisconnected())) {
            dispatchMeterRelayCommand(saved, "RECONNECT_RELAY", "Balance restored via recharge");
            notifyFlatResidents(saved,
                    "Prepaid Meter Reconnected",
                    "Meter for unit " + saved.getUnitNumber()
                            + " reconnected. New balance: ₹" + saved.getBalance().setScale(2, RoundingMode.HALF_UP) + ".",
                    false);
        }
        return saved;
    }

    private void dispatchMeterRelayCommand(PrepaidMeterAccount account, String action, String reason) {
        if (iotAlertsRedisPublisher == null || account.getCommunityId() == null) return;
        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("eventType", "PREPAID_METER_RELAY");
            payload.put("action", action);
            payload.put("meterId", account.getMeterId());
            payload.put("unitNumber", account.getUnitNumber() != null ? account.getUnitNumber() : "");
            payload.put("balance", account.getBalance());
            payload.put("threshold", account.getLowBalanceThreshold());
            payload.put("disconnected", Boolean.TRUE.equals(account.getIsDisconnected()));
            payload.put("reason", reason);
            payload.put("timestamp", Instant.now().toString());
            iotAlertsRedisPublisher.publishAlert(account.getCommunityId(), payload);
        } catch (Exception ex) {
            log.warn("Failed to publish meter relay command {} for meter {}: {}", action, account.getMeterId(), ex.getMessage());
        }
    }

    private void notifyFlatResidents(PrepaidMeterAccount account, String title, String body, boolean critical) {
        if (userRepository == null || account.getCommunityId() == null
                || account.getUnitNumber() == null || account.getUnitNumber().isBlank()) {
            return;
        }
        try {
            List<AppUser> residents = userRepository.findByCommunityIdAndFlatNoQuery(
                    account.getCommunityId(), account.getUnitNumber().trim());
            for (AppUser resident : residents) {
                if (resident == null || resident.getId() == null) continue;
                if (notificationManagementService != null) {
                    try {
                        notificationManagementService.createNotification(
                                resident.getId(),
                                NotificationType.GENERAL,
                                NotificationCategory.COMMUNITY,
                                title,
                                body,
                                "/meters",
                                ReferenceType.COMMUNITY,
                                account.getMeterId(),
                                critical ? NotificationPriority.URGENT : NotificationPriority.HIGH,
                                null,
                                account.getCommunityId()
                        );
                    } catch (Exception ex) {
                        log.warn("Failed to persist meter alert for user {}: {}", resident.getId(), ex.getMessage());
                    }
                }
                if (unifiedNotificationService != null) {
                    try {
                        Map<String, Object> data = Map.of(
                                "type", critical ? "METER_DISCONNECTED" : "METER_LOW_BALANCE",
                                "meterId", account.getMeterId(),
                                "unitNumber", account.getUnitNumber()
                        );
                        var req = NotificationDtos.UnifiedNotificationRequest.builder()
                                .recipientUserId(resident.getId())
                                .category(NotificationEnums.NotificationCategory.FINANCIAL_BILLING)
                                .priority(critical ? NotificationEnums.NotificationPriority.CRITICAL
                                        : NotificationEnums.NotificationPriority.HIGH)
                                .strategy(NotificationEnums.DeliveryStrategy.PREFERENCE_BASED)
                                .explicitChannels(List.of(
                                        NotificationEnums.NotificationChannel.IN_APP,
                                        NotificationEnums.NotificationChannel.PUSH))
                                .title(title)
                                .body(body)
                                .data(data)
                                .actionUrl("/meters")
                                .build();
                        unifiedNotificationService.orchestrate(req);
                    } catch (Exception ex) {
                        log.warn("Failed to push meter alert for user {}: {}", resident.getId(), ex.getMessage());
                    }
                }
            }
        } catch (Exception ex) {
            log.warn("Failed to resolve residents for meter {} alert: {}", account.getMeterId(), ex.getMessage());
        }
    }

    public List<PrepaidMeterAccount> getAccountsByCommunity(Long communityId) {
        return accountRepository.findByCommunityId(communityId);
    }

    public List<LowBalanceAlert> checkLowBalanceAlerts() {
        List<PrepaidMeterAccount> accounts = accountRepository.findAccountsNeedingLowBalanceAlert();
        List<LowBalanceAlert> alerts = new ArrayList<>();
        for (PrepaidMeterAccount account : accounts) {
            alerts.add(new LowBalanceAlert(account.getMeterId(), account.getCommunityId(),
                    account.getUnitNumber(), account.getBalance(), account.getLowBalanceThreshold()));
        }
        return alerts;
    }

    public record DeductionResult(Long meterId, boolean success, String message,
                                   BigDecimal amountDeducted, BigDecimal remainingBalance,
                                   boolean lowBalanceAlert, boolean disconnected) {
        public DeductionResult(Long meterId, boolean success, String message,
                               BigDecimal amountDeducted, BigDecimal remainingBalance) {
            this(meterId, success, message, amountDeducted, remainingBalance, false, false);
        }
    }

    public record LowBalanceAlert(Long meterId, Long communityId, String unitNumber,
                                   BigDecimal balance, BigDecimal threshold) {}
}
