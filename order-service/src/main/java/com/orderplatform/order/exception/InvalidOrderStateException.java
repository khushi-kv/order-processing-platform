package com.orderplatform.order.exception;

/** Thrown when an order's status doesn't allow the change, e.g. cancelling a CONFIRMED order; mapped to 409. */
public class InvalidOrderStateException extends RuntimeException {

    public InvalidOrderStateException(String message) {
        super(message);
    }
}

