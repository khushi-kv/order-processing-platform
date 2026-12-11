package com.orderplatform.product.service;

import com.orderplatform.product.dto.ReservationResult;
import com.orderplatform.product.dto.StockItem;
import com.orderplatform.product.entity.Product;
import com.orderplatform.product.entity.ReservationStatus;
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
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

/**
 * Takes and gives back stock for orders. Called by the Kafka listeners from Day 3, never over HTTP.
 *
 * <p>Each call is one transaction: if any line fails, nothing changes. Two orders racing for the
 * same product are caught by {@code @Version}; the loser is retried in a fresh transaction, up to
 * {@link #MAX_ATTEMPTS} times. Both calls are safe to repeat, because Kafka can deliver twice.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StockService {

    // 10 orders racing for one product needed more than 3 tries (found by StockServiceConcurrencyTest)
    static final int MAX_ATTEMPTS = 10;
    private static final int MIN_WAIT_MS = 20;
    private static final int MAX_WAIT_MS = 100;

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
        return withRetry(orderId, () -> reserveOnce(orderId, quantities));
    }

    /**
     * Gives back everything the order still holds, e.g. after its payment failed. Returns how many
     * lines were released; 0 if the order holds nothing (never reserved, or already released).
     */
    public int release(Long orderId) {
        return withRetry(orderId, () -> releaseOnce(orderId));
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

    private int releaseOnce(Long orderId) {
        // Only rows still RESERVED: a second release finds none, so stock is never given back twice
        List<StockReservation> held = new ArrayList<>(
                reservationRepository.findByOrderIdAndStatus(orderId, ReservationStatus.RESERVED));
        if (held.isEmpty()) {
            log.info("Nothing to release for order {}", orderId);
            return 0;
        }
        held.sort(Comparator.comparing(StockReservation::getProductId));
        for (StockReservation reservation : held) {
            // Plain findById on purpose: a product deleted since the order still gets its stock back
            Product product = productRepository.findById(reservation.getProductId())
                    .orElseThrow(() -> new IllegalStateException("Product " + reservation.getProductId() + " is missing"));
            product.release(reservation.getQuantity());
            reservation.markReleased();
        }
        productRepository.flush();
        return held.size();
    }

    /** Runs the work in its own transaction; on a @Version clash waits a random moment and tries again. */
    private <T> T withRetry(Long orderId, Supplier<T> work) {
        for (int attempt = 1; ; attempt++) {
            try {
                return transactionTemplate.execute(status -> work.get());
            } catch (ObjectOptimisticLockingFailureException clash) {
                if (attempt == MAX_ATTEMPTS) {
                    throw clash;
                }
                log.info("Stock clash for order {}, retrying (attempt {} of {})", orderId, attempt + 1, MAX_ATTEMPTS);
                pause();
            }
        }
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

    /**
     * Waits a random 20–100 ms. Random, not fixed: with a fixed wait every loser retries at the
     * same moment and they all clash again.
     */
    private static void pause() {
        try {
            Thread.sleep(ThreadLocalRandom.current().nextInt(MIN_WAIT_MS, MAX_WAIT_MS + 1));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while retrying a stock reservation", e);
        }
    }
}
