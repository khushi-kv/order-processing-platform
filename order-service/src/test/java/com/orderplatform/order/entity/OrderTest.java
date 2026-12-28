package com.orderplatform.order.entity;

import com.orderplatform.order.exception.InvalidOrderStateException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderTest {

    @Test
    void aNewOrderIsCreatedWithNoPriceYet() {
        Order order = new Order(7L, "key-1");

        assertThat(order.getUserId()).isEqualTo(7L);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CREATED);
        assertThat(order.getTotalAmount()).isNull();
        assertThat(order.getCancelReason()).isNull();
    }

    @Test
    void theSameProductTwiceIsMergedIntoOneLine() {
        Order order = new Order(7L, "key-1");

        order.addItem(1L, 2);
        order.addItem(2L, 1);
        order.addItem(1L, 1);

        assertThat(order.getItems()).hasSize(2);
        assertThat(order.getItems().get(0).getProductId()).isEqualTo(1L);
        assertThat(order.getItems().get(0).getQuantity()).isEqualTo(3);
        assertThat(order.getItems().get(1).getQuantity()).isEqualTo(1);
        assertThat(order.getItems().get(0).getUnitPrice()).isNull();
    }

    @Test
    void mergedQuantityCannotExceedTheLimit() {
        Order order = new Order(7L, "key-1");
        order.addItem(1L, 60);

        assertThatThrownBy(() -> order.addItem(1L, 41))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cannot exceed 100 (requested 101)");
        assertThat(order.getItems().get(0).getQuantity()).isEqualTo(60);
    }

    @Test
    void quantityMustBePositive() {
        Order order = new Order(7L, "key-1");

        assertThatThrownBy(() -> order.addItem(1L, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void cancellingKeepsTheReason() {
        Order order = new Order(7L, "key-1");

        order.cancel("Cancelled by customer");

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(order.getCancelReason()).isEqualTo("Cancelled by customer");
    }

    @Test
    void aCancelledOrderCannotBeCancelledAgainOrChanged() {
        Order order = new Order(7L, "key-1");
        order.cancel("Out of stock");

        assertThatThrownBy(() -> order.cancel("Again")).isInstanceOf(InvalidOrderStateException.class);
        assertThatThrownBy(() -> order.addItem(1L, 1)).isInstanceOf(IllegalStateException.class);
        assertThat(order.getCancelReason()).isEqualTo("Out of stock");
    }

    @Test
    void aCancelReasonIsRequired() {
        Order order = new Order(7L, "key-1");

        assertThatThrownBy(() -> order.cancel(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CREATED);
    }

    @Test
    void theItemListCannotBeChangedFromOutside() {
        Order order = new Order(7L, "key-1");
        order.addItem(1L, 1);

        assertThatThrownBy(() -> order.getItems().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void sameItemsMeansSameProductsAndQuantitiesInAnySequence() {
        Order first = new Order(7L, "key-1");
        first.addItem(1L, 2);
        first.addItem(2L, 1);
        Order again = new Order(7L, "key-1");
        again.addItem(2L, 1);
        again.addItem(1L, 2);
        Order different = new Order(7L, "key-1");
        different.addItem(1L, 2);

        assertThat(first.hasSameItemsAs(again)).isTrue();
        assertThat(first.hasSameItemsAs(different)).isFalse();
    }

    @Test
    void theIdempotencyKeyMustBe1To100Characters() {
        String tooLong = "k".repeat(101);

        assertThatThrownBy(() -> new Order(7L, " ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Order(7L, tooLong)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void stockReservedKeepsEachPriceAndTheTotal() {
        Order order = new Order(7L, "key-1");
        order.addItem(1L, 2);
        order.addItem(2L, 1);

        order.markStockReserved(Map.of(1L, new BigDecimal("499.00"), 2L, new BigDecimal("100.00")),
                new BigDecimal("1098.00"));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.STOCK_RESERVED);
        assertThat(order.getTotalAmount()).isEqualByComparingTo("1098.00");
        assertThat(order.getItems().get(0).getUnitPrice()).isEqualByComparingTo("499.00");
        assertThat(order.getItems().get(1).getUnitPrice()).isEqualByComparingTo("100.00");
    }

    @Test
    void stockReservedWithAMissingPriceChangesNothing() {
        Order order = new Order(7L, "key-1");
        order.addItem(1L, 2);
        order.addItem(2L, 1);

        assertThatThrownBy(() -> order.markStockReserved(Map.of(1L, new BigDecimal("499.00")),
                new BigDecimal("998.00")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no valid price for product 2");
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CREATED);
        assertThat(order.getTotalAmount()).isNull();
        assertThat(order.getItems().get(0).getUnitPrice()).isNull();
    }

    @Test
    void aCancelledOrderCannotBecomeStockReserved() {
        Order order = new Order(7L, "key-1");
        order.addItem(1L, 2);
        order.cancel("Cancelled by customer");

        assertThatThrownBy(() -> order.markStockReserved(Map.of(1L, new BigDecimal("499.00")),
                new BigDecimal("998.00")))
                .isInstanceOf(InvalidOrderStateException.class);
        assertThat(order.getTotalAmount()).isNull();
    }

    @Test
    void aPaidOrderIsConfirmedAndCanNoLongerBeCancelled() {
        Order order = new Order(7L, "key-1");
        order.addItem(1L, 1);
        order.markStockReserved(Map.of(1L, new BigDecimal("499.00")), new BigDecimal("499.00"));

        order.confirm();

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThatThrownBy(() -> order.cancel("Too late")).isInstanceOf(InvalidOrderStateException.class);
    }

    @Test
    void anOrderWithoutReservedStockCannotBeConfirmed() {
        Order order = new Order(7L, "key-1");
        order.addItem(1L, 1);

        assertThatThrownBy(order::confirm).isInstanceOf(InvalidOrderStateException.class);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CREATED);
    }
}
