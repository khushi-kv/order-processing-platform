package com.orderplatform.order.entity;

import org.junit.jupiter.api.Test;

import static com.orderplatform.order.entity.OrderStatus.CANCELLED;
import static com.orderplatform.order.entity.OrderStatus.CONFIRMED;
import static com.orderplatform.order.entity.OrderStatus.CREATED;
import static com.orderplatform.order.entity.OrderStatus.STOCK_RESERVED;
import static org.assertj.core.api.Assertions.assertThat;

class OrderStatusTest {

    @Test
    void createdCanBeReservedOrCancelled() {
        assertThat(CREATED.canMoveTo(STOCK_RESERVED)).isTrue();
        assertThat(CREATED.canMoveTo(CANCELLED)).isTrue();
        assertThat(CREATED.canMoveTo(CONFIRMED)).isFalse();
        assertThat(CREATED.canMoveTo(CREATED)).isFalse();
    }

    @Test
    void stockReservedCanBeConfirmedOrCancelled() {
        assertThat(STOCK_RESERVED.canMoveTo(CONFIRMED)).isTrue();
        assertThat(STOCK_RESERVED.canMoveTo(CANCELLED)).isTrue();
        assertThat(STOCK_RESERVED.canMoveTo(CREATED)).isFalse();
    }

    @Test
    void confirmedAndCancelledAreFinal() {
        for (OrderStatus next : OrderStatus.values()) {
            assertThat(CONFIRMED.canMoveTo(next)).isFalse();
            assertThat(CANCELLED.canMoveTo(next)).isFalse();
        }
        assertThat(CONFIRMED.isFinal()).isTrue();
        assertThat(CANCELLED.isFinal()).isTrue();
        assertThat(CREATED.isFinal()).isFalse();
    }
}
