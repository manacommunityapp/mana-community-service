package com.manacommunity.api.slice.repository;

import com.manacommunity.api.cfbos.approval.entity.ApprovalRequest;
import com.manacommunity.api.cfbos.approval.repository.ApprovalRequestRepository;
import com.manacommunity.api.cfbos.shared.enums.ApprovalState;
import com.manacommunity.api.support.BaseRepositoryTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import static org.assertj.core.api.Assertions.assertThat;

/** Pending requests are listed per society, and the locking lookup used for a decision finds them. */
class ApprovalRequestScopeTest extends BaseRepositoryTest {

    @Autowired ApprovalRequestRepository requests;
    @Autowired TestEntityManager em;

    @Test
    void aSocietyListsOnlyItsOwnPendingRequests() {
        ApprovalRequest own = pending(1L);
        pending(2L);
        pending(null);
        em.flush();
        em.clear();

        assertThat(requests.findByStatusAndCommunityId(ApprovalState.PENDING, 1L))
                .extracting(ApprovalRequest::getId).containsExactly(own.getId());
        assertThat(requests.findForDecision(own.getId())).isPresent();
    }

    private ApprovalRequest pending(Long communityId) {
        return em.persist(ApprovalRequest.builder().entityType("EXPENSE").entityId(5L).submittedBy(10L)
                .submittedAt(java.time.LocalDateTime.now()).communityId(communityId).build());
    }
}
