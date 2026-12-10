package com.orderplatform.product.service;

import com.orderplatform.product.dto.ReservationResult;
import com.orderplatform.product.dto.StockItem;
import com.orderplatform.product.entity.Product;
import com.orderplatform.product.entity.StockReservation;
import com.orderplatform.product.exception.InsufficientStockException;
import com.orderplatform.product.repository.ProductRepository;
import com.orderplatform.product.repository.StockReservationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Takes and gives back stock for orders. Called by the Kafka listener from Day 3, never over HTTP.
 *
 * <p>Reserving is all or nothing: one transaction, so if any line fails, no stock is taken.
 * Two orders racing for the same product are caught by {@code @Version}; the loser is retried
 * in a fresh transaction, up to {@link #MAX_ATTEMPTS} times.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StockService {

    static final int MAX_ATTEMPTS = 3;
    private static final long RETRY_WAIT_MS = 50;

    private final ProductRepository productRepository;
    private final StockReservationRepository reservationRepository;
    private final TransactionTemplate transactionTemplate;

    /**
     * Reserves every item for the order, or none of them.
     *
     * @throws InsufficientStockException if a product is missing, deleted or short on stock
     */
    public ReservationResult reserve(Long orderId, List<StockItem> items) {
        Map<Long, Integer> quantities = mergeAndSort(items);
        for (int attempt = 1; ; attempt++) {
            try {
                return transactionTemplate.execute(status -> reserveOnce(orderId, quantities));
            } catch (ObjectOptimisticLockingFailureException clash) {
                if (attempt == MAX_ATTEMPTS) {
                    throw clash;
                }
                log.info("Stock clash for order {}, retrying (attempt {} of {})", orderId, attempt + 1, MAX_ATTEMPTS);
                pause();
            }
        }
    }

    private ReservationResult reserveOnce(Long orderId, Map<Long, Integer> quantities) {
        // The same order can arrive twice (Kafka redelivers); answer with what was already reserved
        List<StockReservation> existing = reservationRepository.findByOrderId(orderId);
        if (!existing.isEmpty()) {
            return ReservationResult.from(orderId, existing);
        }

        List<StockReservation> reservations = new ArrayList<>();
        // quantities is sorted by product id, so every order touches products in the same order
        for (Map.Entry<Long, Integer> item : quantities.entrySet()) {
            Product product = productRepository.findById(item.getKey())
                    .orElseThrow(() -> new InsufficientStockException("Product " + item.getKey() + " is not available"));
            product.reserve(item.getValue());
            reservations.add(new StockReservation(orderId, product.getId(), item.getValue(), product.getPrice()));
        }
        reservationRepository.saveAll(reservations);
        // Write now, so a @Version clash shows up here (and is retried) instead of at commit
        productRepository.flush();
        return ReservationResult.from(orderId, reservations);
    }

    /** Mouse x2 + Mouse x1 becomes Mouse x3; the map is sorted by product id. */
    private static Map<Long, Integer> mergeAndSort(List<StockItem> items) {
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("An order needs at least one item");
        }
        Map<Long, Integer> quantities = new TreeMap<>();
        for (StockItem item : items) {
            if (item.productId() == null || item.quantity() <= 0) {
                throw new IllegalArgumentException("Each item needs a product id and a positive quantity");
            }
            quantities.merge(item.productId(), item.quantity(), Integer::sum);
        }
        return quantities;
    }

    private static void pause() {
        try {
            Thread.sleep(RETRY_WAIT_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while retrying a stock reservation", e);
        }
    }
}
