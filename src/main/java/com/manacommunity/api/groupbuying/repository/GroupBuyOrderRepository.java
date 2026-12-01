package com.manacommunity.api.groupbuying.repository;

import com.manacommunity.api.groupbuying.model.GroupBuyOrder;
import com.manacommunity.api.groupbuying.model.OrderStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;

@Repository
public interface GroupBuyOrderRepository extends JpaRepository<GroupBuyOrder, Long> {
    List<GroupBuyOrder> findByUserIdOrderByCreatedAtDesc(Long userId);
    List<GroupBuyOrder> findByCommunityIdOrderByCreatedAtDesc(Long communityId);
    List<GroupBuyOrder> findByDealId(Long dealId);
    Optional<GroupBuyOrder> findByQrToken(String qrToken);
    Optional<GroupBuyOrder> findByOrderNumber(String orderNumber);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<GroupBuyOrder> findByCommerceOrderId(Long commerceOrderId);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<GroupBuyOrder> findByStatusAndReservedUntilBefore(OrderStatus status, LocalDateTime now);
}
