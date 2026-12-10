package com.manacommunity.api.payments.model;

public enum PaymentOrderStatus {
    INITIATED, PENDING, SUCCESS, FAILED,
    REFUND_PENDING, REFUNDED, PARTIALLY_REFUNDED, VOIDED, EXPIRED;

    /** Nothing more can happen to the order. An EXPIRED one is not: it can be retried, or paid late. */
    public boolean isTerminal() {
        return this == FAILED || this == VOIDED || this == REFUNDED;
    }

    public boolean isRefundable() {
        return this == SUCCESS;
    }
}
