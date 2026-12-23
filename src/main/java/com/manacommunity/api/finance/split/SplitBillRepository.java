package com.manacommunity.api.finance.split;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface SplitBillRepository extends JpaRepository<SplitBill, Long> {
    @Query("select distinct s from SplitBill s left join s.members m "
            + "where s.createdBy = :userId or m.memberUserId = :userId order by s.createdAt desc")
    List<SplitBill> findVisibleTo(@Param("userId") Long userId);
}
