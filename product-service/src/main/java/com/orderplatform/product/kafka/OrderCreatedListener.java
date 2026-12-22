package com.orderplatform.product.kafka;

import com.orderplatform.product.config.KafkaTopicConfig;
import com.orderplatform.product.dto.ReservationResult;
import com.orderplatform.product.dto.StockItem;
import com.orderplatform.product.event.OrderCreatedEvent;
import com.orderplatform.product.event.StockFailedEvent;
import com.orderplatform.product.event.StockReservedEvent;
import com.orderplatform.product.exception.InsufficientStockException;
import com.orderplatform.product.service.StockService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Reads every new order, holds its stock aside and replies with stock-reserved or stock-failed.
 *
 * <p>Kafka moves Product's bookmark (offset) only after this method returns, and it returns only
 * after Kafka has accepted the reply. If the reply can't be sent, the same order arrives again;
 * {@link StockService#reserve} recognises it and holds nothing extra, so the reply is simply resent.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderCreatedListener {

    /** How long to wait for Kafka to accept a reply before treating it as failed. */
    private static final long SEND_TIMEOUT_SECONDS = 10;

    private final StockService stockService;
    private final KafkaTemplate<String, Object> kafkaTemplate;

    @KafkaListener(topics = KafkaTopicConfig.ORDER_CREATED)
    public void onOrderCreated(OrderCreatedEvent order) {
        List<StockItem> items = order.items().stream()
                .map(item -> new StockItem(item.productId(), item.quantity()))
                .toList();
        try {
            ReservationResult result = stockService.reserve(order.orderId(), items);
            reply(KafkaTopicConfig.STOCK_RESERVED, order, StockReservedEvent.of(order, result));
            log.info("Reserved stock for order {} (total {})", order.orderId(), result.total());
        } catch (InsufficientStockException | IllegalArgumentException refused) {
            // A business "no" (out of stock, deleted product, bad item): tell Order, nothing was held
            reply(KafkaTopicConfig.STOCK_FAILED, order, StockFailedEvent.of(order, refused.getMessage()));
            log.info("Could not reserve stock for order {}: {}", order.orderId(), refused.getMessage());
        }
    }

    /** Sends with the order id as key, and waits until Kafka has really accepted it. */
    private void reply(String topic, OrderCreatedEvent order, Object event) {
        try {
            kafkaTemplate.send(topic, order.orderId().toString(), event).get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while replying for order " + order.orderId(), ex);
        } catch (ExecutionException | TimeoutException ex) {
            // Thrown on purpose: the bookmark stays put and Kafka delivers this order again
            throw new IllegalStateException("Could not send " + topic + " for order " + order.orderId(), ex);
        }
    }
}
