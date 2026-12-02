package com.manacommunity.api.finance.repository;

import com.manacommunity.api.config.tenant.TenantContext;
import com.manacommunity.api.finance.entity.FinanceInvoice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public interface FinanceInvoiceRepository extends JpaRepository<FinanceInvoice, Long> {

    // ── Community-scoped queries (use these) ────────────────────────────────────

    @Query("SELECT i FROM FinanceInvoice i WHERE i.communityId=:communityId AND i.fundOwnerType='COMMUNITY' AND i.fundOwnerId=:communityId ORDER BY i.docDate DESC")
    List<FinanceInvoice> findByCommunityIdOrderByDocDateDesc(@Param("communityId") Long communityId);

    @Query("SELECT i FROM FinanceInvoice i WHERE i.communityId=:communityId AND i.fundOwnerType='COMMUNITY' AND i.fundOwnerId=:communityId AND i.status=:status ORDER BY i.docDate DESC")
    List<FinanceInvoice> findByCommunityIdAndStatusOrderByDocDateDesc(@Param("communityId") Long communityId, @Param("status") String status);

    @Query("SELECT i FROM FinanceInvoice i WHERE i.id=:id AND i.communityId=:communityId AND i.fundOwnerType='COMMUNITY' AND i.fundOwnerId=:communityId")
    Optional<FinanceInvoice> findByIdAndCommunityId(@Param("id") Long id, @Param("communityId") Long communityId);

    @Query("SELECT CASE WHEN COUNT(i)>0 THEN true ELSE false END FROM FinanceInvoice i WHERE i.id=:id AND i.communityId=:communityId AND i.fundOwnerType='COMMUNITY' AND i.fundOwnerId=:communityId")
    boolean existsByIdAndCommunityId(@Param("id") Long id, @Param("communityId") Long communityId);

    @Query("SELECT COUNT(i) FROM FinanceInvoice i WHERE i.communityId=:communityId AND i.fundOwnerType='COMMUNITY' AND i.fundOwnerId=:communityId")
    long countByCommunityId(@Param("communityId") Long communityId);

    @Query("SELECT COALESCE(SUM(i.grandTotal), 0) FROM FinanceInvoice i " +
            "WHERE i.status <> 'Paid' AND i.communityId = :communityId AND i.fundOwnerType='COMMUNITY' AND i.fundOwnerId=:communityId")
    BigDecimal sumOutstandingReceivables(@Param("communityId") Long communityId);

    // ── Legacy, platform-wide signatures ───────────────────────────────────────

    /**
     * Kept only so existing callers still compile; it now resolves the community from
     * {@link TenantContext} (populated from the authenticated principal by
     * {@code TenantFilter}) instead of aggregating every tenant's receivables.
     * With no tenant in context it fails closed and returns 0 rather than leaking a
     * platform-wide total.
     */
    default BigDecimal sumOutstandingReceivables() {
        return sumOutstandingReceivables(TenantContext.getCommunityId());
    }

    /** @deprecated unscoped — leaks every community's invoices. Use the communityId variants. */
    @Deprecated
    List<FinanceInvoice> findAllByOrderByDocDateDesc();

    /** @deprecated unscoped — leaks every community's invoices. Use the communityId variants. */
    @Deprecated
    List<FinanceInvoice> findByStatusOrderByDocDateDesc(String status);
}
