package com.manacommunity.api.projects.repository;

import com.manacommunity.api.projects.entity.CommunityProjectExpense;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface CommunityProjectExpenseRepository extends JpaRepository<CommunityProjectExpense, Long> {
    List<CommunityProjectExpense> findByProjectIdInOrderByExpenseDateDescIdDesc(Collection<Long> projectIds);
}
