package com.orderplatform.order.exception;

/** Thrown when an Idempotency-Key is reused for an order with different items; mapped to 409. */
public class IdempotencyConflictException extends RuntimeException {

    public IdempotencyConflictException(String message) {
        super(message);
    }
}
