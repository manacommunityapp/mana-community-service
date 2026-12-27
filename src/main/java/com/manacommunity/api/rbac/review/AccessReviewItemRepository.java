package com.manacommunity.api.rbac.review;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface AccessReviewItemRepository extends JpaRepository<AccessReviewItem, Long> {

    List<AccessReviewItem> findByReviewIdIn(Collection<Long> reviewIds);
}
