package com.orderplatform.order.service;

import com.orderplatform.order.dto.OrderItemRequest;
import com.orderplatform.order.dto.OrderResponse;
import com.orderplatform.order.dto.PlaceOrderRequest;
import com.orderplatform.order.exception.IdempotencyConflictException;
import com.orderplatform.order.repository.OrderRepository;
import com.orderplatform.order.support.PostgresTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Double clicks against a real PostgreSQL: one key, one order. */
class OrderServiceIdempotencyTest extends PostgresTestBase {

    private static final Long USER = 7L;
    private static final PlaceOrderRequest TWO_KEYBOARDS = request(1L, 2);

    @Autowired
    private OrderService orderService;
    @Autowired
    private OrderRepository orderRepository;

    @BeforeEach
    void setUp() {
        orderRepository.deleteAll();
    }

    @Test
    void theSameKeyAgainReturnsTheFirstOrder() {
        OrderResponse first = orderService.place(USER, "click-1", TWO_KEYBOARDS);
        OrderResponse again = orderService.place(USER, "click-1", TWO_KEYBOARDS);

        assertThat(again.id()).isEqualTo(first.id());
        assertThat(again.items()).isEqualTo(first.items());
        assertThat(orderRepository.count()).isEqualTo(1);
    }

    @Test
    void aNewKeyIsANewOrderEvenWithTheSameItems() {
        orderService.place(USER, "click-1", TWO_KEYBOARDS);
        orderService.place(USER, "click-2", TWO_KEYBOARDS);

        assertThat(orderRepository.count()).isEqualTo(2);
    }

    @Test
    void twoCustomersCanUseTheSameKey() {
        OrderResponse mine = orderService.place(USER, "click-1", TWO_KEYBOARDS);
        OrderResponse theirs = orderService.place(8L, "click-1", TWO_KEYBOARDS);

        assertThat(theirs.id()).isNotEqualTo(mine.id());
        assertThat(theirs.userId()).isEqualTo(8L);
    }

    @Test
    void theSameKeyWithDifferentItemsIsRefused() {
        orderService.place(USER, "click-1", TWO_KEYBOARDS);
        PlaceOrderRequest different = request(1L, 5);

        assertThatThrownBy(() -> orderService.place(USER, "click-1", different))
                .isInstanceOf(IdempotencyConflictException.class);
        assertThat(orderRepository.count()).isEqualTo(1);
    }

    /** Repeated, because a race that passes once might just have been lucky timing. */
    @RepeatedTest(5)
    void tenClicksAtTheSameInstantCreateOneOrder() throws Exception {
        int clicks = 10;
        // Every click waits at this gate, then all are let through at the same moment
        CountDownLatch startGate = new CountDownLatch(1);
        Set<Long> orderIds = new HashSet<>();

        try (var pool = Executors.newFixedThreadPool(clicks)) {
            List<Future<OrderResponse>> replies = new ArrayList<>();
            for (int i = 0; i < clicks; i++) {
                replies.add(pool.submit(() -> {
                    startGate.await();
                    return orderService.place(USER, "click-1", TWO_KEYBOARDS);
                }));
            }
            startGate.countDown();
            for (Future<OrderResponse> reply : replies) {
                orderIds.add(reply.get(30, TimeUnit.SECONDS).id());
            }
        }

        assertThat(orderIds).as("every click got the same order").hasSize(1);
        assertThat(orderRepository.count()).as("orders saved").isEqualTo(1);
    }

    private static PlaceOrderRequest request(Long productId, int quantity) {
        return new PlaceOrderRequest(List.of(new OrderItemRequest(productId, quantity)));
    }
}
