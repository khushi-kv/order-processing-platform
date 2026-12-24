package com.orderplatform.order.kafka;

import com.orderplatform.order.config.KafkaTopicConfig;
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
 * <p>Known limit: if Kafka is down at this moment the event is lost and the order stays CREATED.
 * The outbox pattern (phase 2) fixes that.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderEventPublisher {

    private final KafkaTemplate<String, Object> kafkaTemplate;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrderCreated(OrderCreatedEvent event) {
        try {
            // The key keeps all events of one order in the same partition, so they stay in sequence
            kafkaTemplate.send(KafkaTopicConfig.ORDER_CREATED, event.orderId().toString(), event)
                    .whenComplete((result, ex) -> {
                        if (ex == null) {
                            log.info("Sent order-created for order {}", event.orderId());
                        } else {
                            logFailure(event, ex);
                        }
                    });
        } catch (RuntimeException ex) {
            // Kafka unreachable: the order is already saved, so the customer still gets their 201
            logFailure(event, ex);
        }
    }

    private static void logFailure(OrderCreatedEvent event, Throwable ex) {
        log.error("Could not send order-created for order {}", event.orderId(), ex);
    }
}
