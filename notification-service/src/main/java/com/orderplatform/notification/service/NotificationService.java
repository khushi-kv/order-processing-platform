package com.orderplatform.notification.service;

import com.orderplatform.notification.event.OrderCancelledEvent;
import com.orderplatform.notification.event.OrderConfirmedEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Writes what the customer should be told. For now it is a log line; real emails (phase 2) only
 * need a change in {@link #tell}.
 *
 * <p>Known limit: Order Service can send order-cancelled twice for one order, so the same line can
 * appear twice.
 */
@Slf4j
@Service
public class NotificationService {

    public void orderConfirmed(OrderConfirmedEvent order) {
        tell(order.userId(), "your order %d is confirmed. Total %s".formatted(order.orderId(), order.totalAmount()));
    }

    public void orderCancelled(OrderCancelledEvent order) {
        tell(order.userId(), "your order %d is cancelled. %s".formatted(order.orderId(), order.reason()));
    }

    private void tell(Long userId, String message) {
        log.info("To user {}: {}", userId, message);
    }
}
