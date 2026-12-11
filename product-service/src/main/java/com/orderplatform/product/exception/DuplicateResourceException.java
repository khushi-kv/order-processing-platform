package com.orderplatform.product.exception;

/** Thrown when a unique value (e.g. a SKU) is already taken; mapped to 409. */
public class DuplicateResourceException extends RuntimeException {

    public DuplicateResourceException(String message) {
        super(message);
    }
}
