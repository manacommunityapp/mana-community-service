package com.manacommunity.api.cfbos.accounting.repository;

import com.manacommunity.api.cfbos.accounting.entity.YearOpeningBalance;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface YearOpeningBalanceRepository extends JpaRepository<YearOpeningBalance, Long> {
    List<YearOpeningBalance> findByFiscalYearId(Long fiscalYearId);
}
