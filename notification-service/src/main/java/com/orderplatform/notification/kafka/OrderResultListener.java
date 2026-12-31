package com.orderplatform.notification.kafka;

import com.orderplatform.notification.config.KafkaTopicConfig;
import com.orderplatform.notification.event.OrderCancelledEvent;
import com.orderplatform.notification.event.OrderConfirmedEvent;
import com.orderplatform.notification.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Reads the final result of every order and passes it on to be told to the customer. The two
 * topics carry different messages, so each listener says which class to read its JSON into.
 */
@Component
@RequiredArgsConstructor
public class OrderResultListener {

    private final NotificationService notificationService;

    @KafkaListener(topics = KafkaTopicConfig.ORDER_CONFIRMED,
            properties = "spring.json.value.default.type=com.orderplatform.notification.event.OrderConfirmedEvent")
    public void onOrderConfirmed(OrderConfirmedEvent order) {
        notificationService.orderConfirmed(order);
    }

    @KafkaListener(topics = KafkaTopicConfig.ORDER_CANCELLED,
            properties = "spring.json.value.default.type=com.orderplatform.notification.event.OrderCancelledEvent")
    public void onOrderCancelled(OrderCancelledEvent order) {
        notificationService.orderCancelled(order);
    }
}
