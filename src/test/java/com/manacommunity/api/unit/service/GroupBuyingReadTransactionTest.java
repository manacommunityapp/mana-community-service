package com.manacommunity.api.unit.service;

import com.manacommunity.api.groupbuying.dto.CreateDemandRequest;
import com.manacommunity.api.groupbuying.model.CommunityDemand;
import com.manacommunity.api.groupbuying.repository.CommunityDemandRepository;
import com.manacommunity.api.groupbuying.service.GroupBuyingService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GroupBuyingReadTransactionTest {
    @Mock private CommunityDemandRepository demands;
    @InjectMocks private GroupBuyingService service;

    private GroupBuyingService proxy() {
        var factory = new ProxyFactory(service);
        factory.addAdvice(new TransactionInterceptor(new TestTransactions(), new AnnotationTransactionAttributeSource()));
        return (GroupBuyingService) factory.getProxy();
    }

    @Test
    void demandReadRunsInsideReadOnlyTransaction() {
        when(demands.findByCommunityIdOrderByUpvotesCountDesc(1L)).thenAnswer(invocation -> {
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive(), "Demand reads must retain the persistence session through response mapping");
            assertTrue(TransactionSynchronizationManager.isCurrentTransactionReadOnly());
            return List.of();
        });
        assertEquals(List.of(), proxy().getDemandBoard(1L, 101L));
    }

    @Test
    void explicitDemandWriteOverridesReadOnlyDefault() {
        when(demands.saveAndFlush(any(CommunityDemand.class))).thenAnswer(invocation -> {
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            assertFalse(TransactionSynchronizationManager.isCurrentTransactionReadOnly(), "Demand writes must retain writable transactions");
            return invocation.getArgument(0);
        });
        var community = new Community();
        community.setId(1L);
        var user = new AppUser();
        user.setId(101L);
        user.setCommunity(community);
        var request = new CreateDemandRequest();
        request.setTitle("Local test demand");
        request.setCategory("Groceries");
        assertEquals("Local test demand", proxy().createDemand(1L, user, request).getTitle());
    }

    private static final class TestTransactions extends AbstractPlatformTransactionManager {
        @Override protected Object doGetTransaction() { return new Object(); }
        @Override protected void doBegin(Object transaction, TransactionDefinition definition) { }
        @Override protected void doCommit(DefaultTransactionStatus status) { }
        @Override protected void doRollback(DefaultTransactionStatus status) { }
    }
}
