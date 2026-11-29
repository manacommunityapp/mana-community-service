package com.manacommunity.api.fresh.subscription.repository;

import com.manacommunity.api.fresh.subscription.model.FreshSubscription;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;

@Repository
public interface FreshSubscriptionRepository extends JpaRepository<FreshSubscription, Long> {

    List<FreshSubscription> findByCommunityIdAndStatus(Long communityId, FreshSubscription.Status status);

    List<FreshSubscription> findByResidentIdAndStatus(Long residentId, FreshSubscription.Status status);

    List<FreshSubscription> findByStatus(FreshSubscription.Status status);

    /** Active subscriptions whose delivery-days mask has the given day bit set. */
    List<FreshSubscription> findByStatusAndDeliveryDaysMaskBitwiseAnd(
            FreshSubscription.Status status, int dayBit);

    /** Active subscriptions not currently paused on the given date. */
    List<FreshSubscription> findByStatusAndEndDateIsNullOrEndDateGreaterThanEqual(
            FreshSubscription.Status status, LocalDate date);
}
