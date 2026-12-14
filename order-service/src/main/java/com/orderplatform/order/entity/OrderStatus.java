package com.orderplatform.order.entity;

/**
 * Where an order is in the saga. The allowed moves live here, in one place:
 * <pre>
 * CREATED ──▶ STOCK_RESERVED ──▶ CONFIRMED
 *    │              │
 *    └──────────────┴──▶ CANCELLED
 * </pre>
 * CONFIRMED and CANCELLED are final.
 */
public enum OrderStatus {
    /** Saved; waiting for Product to reserve the stock. */
    CREATED,
    /** Stock is held and prices are known; waiting for Payment. */
    STOCK_RESERVED,
    /** Paid. Final. */
    CONFIRMED,
    /** Out of stock, payment failed, or cancelled by the customer. Final. */
    CANCELLED;

    public boolean canMoveTo(OrderStatus next) {
        return switch (this) {
            case CREATED -> next == STOCK_RESERVED || next == CANCELLED;
            case STOCK_RESERVED -> next == CONFIRMED || next == CANCELLED;
            case CONFIRMED, CANCELLED -> false;
        };
    }

    public boolean isFinal() {
        return this == CONFIRMED || this == CANCELLED;
    }
}
