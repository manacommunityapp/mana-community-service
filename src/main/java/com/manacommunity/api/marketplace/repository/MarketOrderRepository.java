package com.manacommunity.api.marketplace.repository;

import com.manacommunity.api.marketplace.entity.MarketOrder;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

@Repository
public interface MarketOrderRepository extends JpaRepository<MarketOrder, Long> {

    interface SellerCustomerSummary {
        Long getBuyerId();
        String getBuyerName();
        Long getOrderCount();
        java.time.LocalDateTime getLatestOrderAt();
    }

    @Query(value = "SELECT o.buyer.id AS buyerId, COALESCE(o.buyer.fullName, o.buyer.email) AS buyerName, " +
            "COUNT(o.id) AS orderCount, MAX(o.createdAt) AS latestOrderAt FROM MarketOrder o " +
            "WHERE o.seller.id = :sellerId AND o.community.id = :communityId AND o.buyer IS NOT NULL " +
            "GROUP BY o.buyer.id, o.buyer.fullName, o.buyer.email ORDER BY MAX(o.createdAt) DESC",
            countQuery = "SELECT COUNT(DISTINCT o.buyer.id) FROM MarketOrder o " +
                    "WHERE o.seller.id = :sellerId AND o.community.id = :communityId AND o.buyer IS NOT NULL")
    Page<SellerCustomerSummary> findSellerCustomers(@Param("sellerId") Long sellerId,
                                                     @Param("communityId") Long communityId,
                                                     Pageable pageable);

    Optional<MarketOrder> findByOrderNumber(String orderNumber);

    Page<MarketOrder> findByBuyerId(Long buyerId, Pageable pageable);

    Page<MarketOrder> findByBuyerIdAndCommunityId(Long buyerId, Long communityId, Pageable pageable);

    Page<MarketOrder> findBySellerId(Long sellerId, Pageable pageable);

    Page<MarketOrder> findBySellerIdAndCommunityId(Long sellerId, Long communityId, Pageable pageable);

    Page<MarketOrder> findByCommunityId(Long communityId, Pageable pageable);

    @Query("SELECT COALESCE(SUM(o.totalAmount), 0) FROM MarketOrder o WHERE o.seller.id = :sellerId AND o.status = 'COMPLETED'")
    BigDecimal calculateSellerGmv(@Param("sellerId") Long sellerId);

    @Query("SELECT COALESCE(SUM(o.totalAmount), 0) FROM MarketOrder o WHERE o.community.id = :communityId AND o.status = 'COMPLETED'")
    BigDecimal calculateCommunityGmv(@Param("communityId") Long communityId);

    int countBySellerId(Long sellerId);

    int countByCommunityId(Long communityId);

    @Query("SELECT COUNT(o) FROM MarketOrder o WHERE o.status = " +
           "com.manacommunity.api.marketplace.entity.MarketOrder.OrderStatus.COMPLETED " +
           "AND o.createdAt BETWEEN :from AND :to")
    long countCompletedPlatformOrders(@Param("from") java.time.LocalDateTime from,
                                      @Param("to") java.time.LocalDateTime to);

    @Query("SELECT o.buyer.id, COUNT(o) FROM MarketOrder o WHERE o.buyer.id IS NOT NULL AND o.status = " +
           "com.manacommunity.api.marketplace.entity.MarketOrder.OrderStatus.COMPLETED " +
           "AND o.createdAt BETWEEN :from AND :to GROUP BY o.buyer.id")
    List<Object[]> completedOrderCountsByBuyer(@Param("from") java.time.LocalDateTime from,
                                               @Param("to") java.time.LocalDateTime to);

    @Query("SELECT CASE WHEN COUNT(o) > 0 THEN true ELSE false END FROM MarketOrder o JOIN o.items i " +
           "WHERE o.buyer.id = :buyerId AND i.listing.id = :listingId " +
           "AND o.status IN (com.manacommunity.api.marketplace.entity.MarketOrder.OrderStatus.DELIVERED, " +
           "com.manacommunity.api.marketplace.entity.MarketOrder.OrderStatus.COMPLETED)")
    boolean existsCompletedPurchaseForListing(@Param("buyerId") Long buyerId,
                                              @Param("listingId") Long listingId);
}
