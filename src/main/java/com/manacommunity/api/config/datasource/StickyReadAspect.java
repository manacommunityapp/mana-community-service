package com.manacommunity.api.config.datasource;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Aspect
@Component
@Order(1)
public class StickyReadAspect {

    @Around("@annotation(transactional) && within(com.manacommunity.api..*)")
    public Object aroundTransactional(ProceedingJoinPoint pjp, Transactional transactional) throws Throwable {
        if (transactional.readOnly()) {
            return pjp.proceed();
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            // Running inside an existing transaction — register a hook that fires after commit.
            // This correctly skips marking when the transaction rolls back.
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    StickyReadContext.markWritten();
                }
            });
            return pjp.proceed();
        }
        // Running outside any transaction — the transaction will begin/commit inside proceed().
        // If proceed() returns without throwing, the transaction committed successfully.
        Object result = pjp.proceed();
        StickyReadContext.markWritten();
        return result;
    }
}
