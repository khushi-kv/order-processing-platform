package com.orderplatform.product.service;

import com.orderplatform.product.dto.StockItem;
import com.orderplatform.product.entity.Product;
import com.orderplatform.product.exception.InsufficientStockException;
import com.orderplatform.product.repository.ProductRepository;
import com.orderplatform.product.repository.StockReservationRepository;
import com.orderplatform.product.support.PostgresTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Day 2 "done when": many orders hitting the same product at the same moment never oversell.
 * Runs a few times, because a race that passes once might just have been lucky timing.
 */
class StockServiceConcurrencyTest extends PostgresTestBase {

    private static final int STOCK = 5;
    private static final int CUSTOMERS = 10;

    @Autowired
    private StockService stockService;
    @Autowired
    private ProductRepository productRepository;
    @Autowired
    private StockReservationRepository reservationRepository;

    private Product keyboard;

    @BeforeEach
    void setUp() {
        reservationRepository.deleteAll();
        productRepository.deleteAll();
        keyboard = productRepository.save(new Product("Keyboard", "KB-1", new BigDecimal("1000.00"), STOCK));
    }

    @RepeatedTest(3)
    void tenOrdersRacingForFiveKeyboardsSellExactlyFive() throws Exception {
        // Every customer waits at this gate, then all are let through at the same moment
        CountDownLatch startGate = new CountDownLatch(1);
        ExecutorService customers = Executors.newFixedThreadPool(CUSTOMERS);
        List<Future<Outcome>> outcomes = new ArrayList<>();

        for (long orderId = 1; orderId <= CUSTOMERS; orderId++) {
            long id = orderId;
            outcomes.add(customers.submit(() -> {
                startGate.await();
                try {
                    stockService.reserve(id, List.of(new StockItem(keyboard.getId(), 1)));
                    return Outcome.BOUGHT;
                } catch (InsufficientStockException soldOut) {
                    return Outcome.SOLD_OUT;
                }
            }));
        }
        startGate.countDown();

        int bought = 0;
        int soldOut = 0;
        for (Future<Outcome> outcome : outcomes) {
            if (outcome.get(30, TimeUnit.SECONDS) == Outcome.BOUGHT) {
                bought++;
            } else {
                soldOut++;
            }
        }
        customers.shutdown();

        assertThat(bought).as("orders that got a keyboard").isEqualTo(STOCK);
        assertThat(soldOut).as("orders told 'not enough stock'").isEqualTo(CUSTOMERS - STOCK);
        assertThat(productRepository.findById(keyboard.getId()).orElseThrow().getStock()).as("stock left").isZero();
        assertThat(reservationRepository.findAll()).as("receipts saved").hasSize(STOCK);
    }

    private enum Outcome { BOUGHT, SOLD_OUT }
}
