package com.manacommunity.api.cfbos.treasury.repository;

import com.manacommunity.api.cfbos.treasury.entity.BankStatementMapping;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BankStatementMappingRepository extends JpaRepository<BankStatementMapping, Long> {
}
