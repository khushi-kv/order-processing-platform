package com.orderplatform.order.service;

import com.orderplatform.order.dto.OrderItemRequest;
import com.orderplatform.order.dto.OrderResponse;
import com.orderplatform.order.dto.PageResponse;
import com.orderplatform.order.dto.PlaceOrderRequest;
import com.orderplatform.order.entity.Order;
import com.orderplatform.order.entity.OrderStatus;
import com.orderplatform.order.event.OrderCancelledEvent;
import com.orderplatform.order.event.OrderConfirmedEvent;
import com.orderplatform.order.event.OrderCreatedEvent;
import com.orderplatform.order.exception.IdempotencyConflictException;
import com.orderplatform.order.exception.ResourceNotFoundException;
import com.orderplatform.order.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;

/**
 * Place, view, list and cancel a customer's own orders. The rules (merging, limits, status moves)
 * live in {@link Order}; the userId always comes from the caller's JWT, never from the request body.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {

    static final String CANCELLED_BY_CUSTOMER = "Cancelled by customer";

    /** Newest first; id breaks ties so an order never shows up on two pages. */
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "createdAt", "id");

    private final OrderRepository orderRepository;
    private final TransactionTemplate transactionTemplate;
    private final ApplicationEventPublisher events;

    /**
     * Saves the order as CREATED with no prices; Product checks the products and stock later.
     * A repeated key (double click, or a retry after a lost reply) returns the first order instead.
     *
     * <p>Not @Transactional: when two clicks arrive together the database refuses the second save,
     * and that failed transaction must end before the first order can be read.
     */
    public OrderResponse place(Long userId, String idempotencyKey, PlaceOrderRequest request) {
        Order order = new Order(userId, idempotencyKey);
        for (OrderItemRequest item : request.items()) {
            order.addItem(item.productId(), item.quantity());
        }

        Optional<OrderResponse> earlier = findEarlier(order);
        if (earlier.isPresent()) {
            return earlier.get();
        }
        try {
            return transactionTemplate.execute(status -> {
                Order saved = orderRepository.saveAndFlush(order);
                // Goes to Kafka only after this transaction commits (see OrderEventPublisher)
                events.publishEvent(OrderCreatedEvent.from(saved));
                return OrderResponse.from(saved);
            });
        } catch (DataIntegrityViolationException ex) {
            // The other click won the race; if it wasn't that, the error is real
            return findEarlier(order).orElseThrow(() -> ex);
        }
    }

    /** The order already placed with the same key; refused if that order had different items. */
    private Optional<OrderResponse> findEarlier(Order order) {
        return transactionTemplate.execute(status -> orderRepository
                .findByUserIdAndIdempotencyKey(order.getUserId(), order.getIdempotencyKey())
                .map(earlier -> {
                    if (!earlier.hasSameItemsAs(order)) {
                        throw new IdempotencyConflictException(
                                "This Idempotency-Key was already used for an order with different items");
                    }
                    return OrderResponse.from(earlier);
                }));
    }

    @Transactional(readOnly = true)
    public OrderResponse get(Long userId, Long orderId) {
        return OrderResponse.from(findOwn(userId, orderId));
    }

    /** Uses only the page number and size; the order is always newest first. */
    @Transactional(readOnly = true)
    public PageResponse<OrderResponse> listMine(Long userId, Pageable pageable) {
        Pageable newestFirst = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), NEWEST_FIRST);
        return PageResponse.from(orderRepository.findByUserId(userId, newestFirst).map(OrderResponse::from));
    }

    /** Also tells Product to give back the stock, if it holds any for this order. */
    @Transactional
    public OrderResponse cancel(Long userId, Long orderId) {
        Order order = findOwn(userId, orderId);
        order.cancel(CANCELLED_BY_CUSTOMER);
        // flush now so a clash with another update of this order (@Version) fails here,
        // and the response carries the new updatedAt
        Order saved = orderRepository.saveAndFlush(order);
        events.publishEvent(OrderCancelledEvent.from(saved));
        return OrderResponse.from(saved);
    }

    /**
     * Product held the stock: keep the prices and total, status STOCK_RESERVED. A repeated reply
     * changes nothing. If the order was cancelled in the meantime, Product may have read that cancel
     * before it held the stock, so order-cancelled is sent again.
     */
    @Transactional
    public void recordStockReserved(Long orderId, Map<Long, BigDecimal> unitPrices, BigDecimal total) {
        Order order = orderRepository.findById(orderId).orElse(null);
        if (order == null) {
            log.warn("stock-reserved for unknown order {}: skipped", orderId);
        } else if (order.getStatus() == OrderStatus.CANCELLED) {
            log.info("stock-reserved for order {}, which is already CANCELLED: asking for the stock back", orderId);
            events.publishEvent(OrderCancelledEvent.from(order));
        } else if (order.getStatus() != OrderStatus.CREATED) {
            log.info("stock-reserved for order {} ignored: it is already {}", orderId, order.getStatus());
        } else {
            order.markStockReserved(unitPrices, total);
            log.info("Order {} is STOCK_RESERVED (total {})", orderId, total);
        }
    }

    /** Product couldn't hold the stock: cancel with its reason. Nothing is held; the event tells the customer. */
    @Transactional
    public void recordStockFailed(Long orderId, String reason) {
        Order order = orderRepository.findById(orderId).orElse(null);
        if (order == null) {
            log.warn("stock-failed for unknown order {}: skipped", orderId);
        } else if (order.getStatus() != OrderStatus.CREATED) {
            log.info("stock-failed for order {} ignored: it is already {}", orderId, order.getStatus());
        } else {
            order.cancel(cancelReason(reason, "Stock could not be reserved"));
            events.publishEvent(OrderCancelledEvent.from(order));
            log.info("Order {} is CANCELLED: {}", orderId, order.getCancelReason());
        }
    }

    /**
     * The order is paid: CONFIRMED. A repeated reply changes nothing.
     *
     * <p>If the order is still CREATED, stock-reserved hasn't been handled yet (it is another topic,
     * so the two can arrive in any sequence). confirm() then throws and Kafka tries again shortly.
     */
    @Transactional
    public void recordPaymentSucceeded(Long orderId) {
        Order order = orderRepository.findById(orderId).orElse(null);
        if (order == null) {
            log.warn("payment-success for unknown order {}: skipped", orderId);
        } else if (order.getStatus() == OrderStatus.CANCELLED) {
            // The customer cancelled while we were charging; giving the money back is phase 2 (refunds)
            log.warn("payment-success for order {} ignored: it is already CANCELLED, needs a refund", orderId);
        } else if (order.getStatus() == OrderStatus.CONFIRMED) {
            log.info("payment-success for order {} ignored: it is already CONFIRMED", orderId);
        } else {
            order.confirm();
            events.publishEvent(OrderConfirmedEvent.from(order));
            log.info("Order {} is CONFIRMED", orderId);
        }
    }

    /** The payment was declined: cancel with the reason and give the stock back. A finished order stays as it is. */
    @Transactional
    public void recordPaymentFailed(Long orderId, String reason) {
        Order order = orderRepository.findById(orderId).orElse(null);
        if (order == null) {
            log.warn("payment-failed for unknown order {}: skipped", orderId);
        } else if (order.getStatus().isFinal()) {
            log.info("payment-failed for order {} ignored: it is already {}", orderId, order.getStatus());
        } else {
            order.cancel(cancelReason(reason == null ? null : "Payment failed: " + reason, "Payment failed"));
            events.publishEvent(OrderCancelledEvent.from(order));
            log.info("Order {} is CANCELLED: {}", orderId, order.getCancelReason());
        }
    }

    /** cancel_reason is required and at most 255 characters. */
    private static String cancelReason(String reason, String fallback) {
        return (reason == null || reason.isBlank()) ? fallback : reason.substring(0, Math.min(reason.length(), 255));
    }

    /** Someone else's order looks the same as a missing one, so ids can't be probed. */
    private Order findOwn(Long userId, Long orderId) {
        return orderRepository.findByIdAndUserId(orderId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Order " + orderId + " not found"));
    }
}
