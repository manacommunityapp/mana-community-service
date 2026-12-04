package com.manacommunity.api.booking.repository;

import com.manacommunity.api.booking.entity.Resource;
import com.manacommunity.api.booking.entity.enums.ResourceStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ResourceRepository extends JpaRepository<Resource, Long>, JpaSpecificationExecutor<Resource> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Resource r WHERE r.id = :id")
    Optional<Resource> findByIdWithPessimisticLock(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<Resource> findByCommunityIdAndBookingGroupKeyAndDeletedFalseOrderByIdAsc(Long communityId, String bookingGroupKey);

    List<Resource> findByCommunityIdAndStatusAndDeletedFalseOrderByNameAsc(Long communityId, ResourceStatus status);

    List<Resource> findByCommunityIdAndDeletedFalseOrderByNameAsc(Long communityId);

    List<Resource> findByCategoryIdAndDeletedFalseOrderByNameAsc(Long categoryId);

    List<Resource> findByCommunityIdAndCategoryIdAndStatusAndDeletedFalse(Long communityId, Long categoryId, ResourceStatus status);

    long countByCommunityIdAndDeletedFalse(Long communityId);

    long countByCategoryIdAndDeletedFalse(Long categoryId);
}
