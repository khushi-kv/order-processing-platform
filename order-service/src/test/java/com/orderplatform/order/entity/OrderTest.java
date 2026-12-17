package com.orderplatform.order.entity;

import com.orderplatform.order.exception.InvalidOrderStateException;
import org.junit.jupiter.api.Test;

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
}
