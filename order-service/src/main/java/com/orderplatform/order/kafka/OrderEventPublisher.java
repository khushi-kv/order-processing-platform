package com.orderplatform.order.kafka;

import com.orderplatform.order.config.KafkaTopicConfig;
import com.orderplatform.order.event.OrderCancelledEvent;
import com.orderplatform.order.event.OrderConfirmedEvent;
import com.orderplatform.order.event.OrderCreatedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Sends order events to Kafka, only after the order is really saved (committed). If the save is
 * rolled back, nothing is sent.
 *
 * <p>Known limit: if Kafka is down at this moment the event is lost: a new order stays CREATED, a
 * cancelled one keeps its stock held. The outbox pattern (phase 2) fixes that.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderEventPublisher {

    private final KafkaTemplate<String, Object> kafkaTemplate;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrderCreated(OrderCreatedEvent event) {
        send(KafkaTopicConfig.ORDER_CREATED, event.orderId(), event);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrderConfirmed(OrderConfirmedEvent event) {
        send(KafkaTopicConfig.ORDER_CONFIRMED, event.orderId(), event);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrderCancelled(OrderCancelledEvent event) {
        send(KafkaTopicConfig.ORDER_CANCELLED, event.orderId(), event);
    }

    private void send(String topic, Long orderId, Object event) {
        try {
            // The key keeps a topic's messages about one order in the same partition, so they stay in sequence
            kafkaTemplate.send(topic, orderId.toString(), event)
                    .whenComplete((result, ex) -> {
                        if (ex == null) {
                            log.info("Sent {} for order {}", topic, orderId);
                        } else {
                            logFailure(topic, orderId, ex);
                        }
                    });
        } catch (RuntimeException ex) {
            // Kafka unreachable: the order is already saved, so the caller still gets a normal answer
            logFailure(topic, orderId, ex);
        }
    }

    private static void logFailure(String topic, Long orderId, Throwable ex) {
        log.error("Could not send {} for order {}", topic, orderId, ex);
    }
}
