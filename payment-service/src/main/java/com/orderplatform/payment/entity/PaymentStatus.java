package com.orderplatform.payment.entity;

/** The result of charging an order. Both are final: a payment is never changed after it is saved. */
public enum PaymentStatus {
    SUCCEEDED,
    FAILED
}
