package com.orderplatform.order.entity;

import com.orderplatform.order.exception.InvalidOrderStateException;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * A customer's order. Status only changes through methods that check {@link OrderStatus#canMoveTo},
 * so an illegal move (e.g. CONFIRMED → CANCELLED) is refused here rather than in scattered ifs.
 * The table is "orders" because ORDER is a reserved word in SQL.
 */
@Entity
@Table(name = "orders")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Order {

    /** Most units of one product in one order (after merging duplicates). */
    public static final int MAX_QUANTITY_PER_PRODUCT = 100;

    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 100;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    /** Sent by the client with each "Place order" click; unique per customer, so a repeat can't create a second order. */
    @Column(name = "idempotency_key", nullable = false, updatable = false, length = MAX_IDEMPOTENCY_KEY_LENGTH)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderStatus status;

    /** Null until stock is reserved and prices are known. */
    @Column(name = "total_amount", precision = 12, scale = 2)
    private BigDecimal totalAmount;

    @Column(name = "cancel_reason")
    private String cancelReason;

    /**
     * Optimistic locking: if the customer cancels while a Kafka listener updates the same order,
     * the second save fails instead of silently overwriting the first.
     */
    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Saving or loading an order includes its items; they belong to it (cascade + orphan removal). */
    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    @Getter(AccessLevel.NONE)
    private List<OrderItem> items = new ArrayList<>();

    public Order(Long userId, String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
            throw new IllegalArgumentException(
                    "Idempotency-Key must be 1 to " + MAX_IDEMPOTENCY_KEY_LENGTH + " characters");
        }
        this.userId = userId;
        this.idempotencyKey = idempotencyKey;
        this.status = OrderStatus.CREATED;
    }

    /** Read-only view; items only change through {@link #addItem}. */
    public List<OrderItem> getItems() {
        return Collections.unmodifiableList(items);
    }

    /** Adds a product; the same product twice is merged into one line (Mouse ×2 + Mouse ×1 → Mouse ×3). */
    public void addItem(Long productId, int quantity) {
        if (status != OrderStatus.CREATED) {
            throw new IllegalStateException("Items can only be added while the order is CREATED");
        }
        if (quantity <= 0) {
            throw new IllegalArgumentException("Quantity must be positive");
        }
        OrderItem existing = items.stream()
                .filter(item -> item.getProductId().equals(productId))
                .findFirst()
                .orElse(null);
        int total = (existing == null ? 0 : existing.getQuantity()) + quantity;
        if (total > MAX_QUANTITY_PER_PRODUCT) {
            throw new IllegalArgumentException("Quantity for product " + productId
                    + " cannot exceed " + MAX_QUANTITY_PER_PRODUCT + " (requested " + total + ")");
        }
        if (existing == null) {
            items.add(new OrderItem(this, productId, quantity));
        } else {
            existing.addQuantity(quantity);
        }
    }

    /** True when both orders ask for the same products and quantities, in any sequence. */
    public boolean hasSameItemsAs(Order other) {
        return quantities().equals(other.quantities());
    }

    private Map<Long, Integer> quantities() {
        return items.stream().collect(Collectors.toMap(OrderItem::getProductId, OrderItem::getQuantity));
    }

    /**
     * Product has held the stock: keep each line's price and the total. Every line must have a
     * price, otherwise nothing changes. Only allowed from CREATED.
     */
    public void markStockReserved(Map<Long, BigDecimal> unitPrices, BigDecimal total) {
        if (total == null || total.signum() <= 0) {
            throw new IllegalArgumentException("Order " + id + ": total must be positive");
        }
        for (OrderItem item : items) {
            BigDecimal price = unitPrices.get(item.getProductId());
            if (price == null || price.signum() <= 0) {
                throw new IllegalArgumentException(
                        "Order " + id + ": no valid price for product " + item.getProductId());
            }
        }
        moveTo(OrderStatus.STOCK_RESERVED);
        items.forEach(item -> item.setUnitPrice(unitPrices.get(item.getProductId())));
        this.totalAmount = total;
    }

    /** The order is paid. Only allowed from STOCK_RESERVED. */
    public void confirm() {
        moveTo(OrderStatus.CONFIRMED);
    }

    /** Cancels the order, keeping why. Refused once the order is CONFIRMED or already CANCELLED. */
    public void cancel(String reason) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("A cancel reason is required");
        }
        moveTo(OrderStatus.CANCELLED);
        this.cancelReason = reason;
    }

    private void moveTo(OrderStatus next) {
        if (!status.canMoveTo(next)) {
            throw new InvalidOrderStateException("Order " + id + " cannot move from " + status + " to " + next);
        }
        status = next;
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }
}
