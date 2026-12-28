package com.orderplatform.order.kafka;

import com.orderplatform.order.config.KafkaTopicConfig;
import com.orderplatform.order.event.PaymentFailedEvent;
import com.orderplatform.order.event.PaymentSucceededEvent;
import com.orderplatform.order.service.OrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Reads Payment's two replies and finishes the order: CONFIRMED or CANCELLED.
 *
 * <p>If the update fails (e.g. "paid" arrives before stock-reserved was handled), the method
 * throws and the message is tried again a second later (see KafkaErrorConfig).
 */
@Component
@RequiredArgsConstructor
public class PaymentReplyListener {

    private final OrderService orderService;

    @KafkaListener(topics = KafkaTopicConfig.PAYMENT_SUCCESS,
            properties = "spring.json.value.default.type=com.orderplatform.order.event.PaymentSucceededEvent")
    public void onPaymentSucceeded(PaymentSucceededEvent reply) {
        orderService.recordPaymentSucceeded(reply.orderId());
    }

    @KafkaListener(topics = KafkaTopicConfig.PAYMENT_FAILED,
            properties = "spring.json.value.default.type=com.orderplatform.order.event.PaymentFailedEvent")
    public void onPaymentFailed(PaymentFailedEvent reply) {
        orderService.recordPaymentFailed(reply.orderId(), reply.reason());
    }
}
