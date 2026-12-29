package com.orderplatform.product.kafka;

import com.orderplatform.product.config.KafkaTopicConfig;
import com.orderplatform.product.event.OrderCancelledEvent;
import com.orderplatform.product.service.StockService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Reads every cancelled order and gives its stock back. No reply is needed: the order is finished.
 *
 * <p>The same cancel can arrive twice, or before the stock was held. {@link StockService#release}
 * gives back only what is still held, so a repeat changes nothing; if the stock is held later,
 * Order Service sends the cancel again.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderCancelledListener {

    private final StockService stockService;

    @KafkaListener(topics = KafkaTopicConfig.ORDER_CANCELLED,
            properties = "spring.json.value.default.type=com.orderplatform.product.event.OrderCancelledEvent")
    public void onOrderCancelled(OrderCancelledEvent order) {
        int released = stockService.release(order.orderId());
        if (released > 0) {
            log.info("Gave back the stock of order {} ({} products): {}", order.orderId(), released, order.reason());
        }
    }
}
