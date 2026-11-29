package com.manacommunity.api.staff.vendor.scheduler;

import com.manacommunity.api.staff.vendor.entity.VendorStaffContract;
import com.manacommunity.api.staff.vendor.repository.VendorStaffContractRepository;
import com.manacommunity.api.staff.vendor.service.VendorStaffInvoiceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.time.YearMonth;
import java.util.Collections;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class VendorInvoiceGenerationScheduler {

    private final VendorStaffContractRepository contractRepository;
    private final VendorStaffInvoiceService invoiceService;

    @Scheduled(cron = "0 0 1 1 * *")
    public void generateMonthlyInvoices() {
        YearMonth lastMonth = YearMonth.now().minusMonths(1);
        List<VendorStaffContract> activeContracts = contractRepository.findByStatus("ACTIVE");
        for (VendorStaffContract contract : activeContracts) {
            try {
                invoiceService.generateInvoice(contract.getId(), lastMonth, Collections.emptyList());
            } catch (IllegalStateException e) {
                log.info("Invoice already exists for contract {} month {}", contract.getId(), lastMonth);
            } catch (Exception e) {
                log.error("Failed to generate invoice for contract {}: {}", contract.getId(), e.getMessage());
            }
        }
    }
}
