package com.orderplatform.product.service;

import com.orderplatform.product.dto.StockItem;
import com.orderplatform.product.entity.Product;
import com.orderplatform.product.entity.ReservationStatus;
import com.orderplatform.product.repository.ProductRepository;
import com.orderplatform.product.repository.StockReservationRepository;
import com.orderplatform.product.support.PostgresTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Releasing against a real database: stock comes back once, even for deleted products. */
class StockServiceReleaseTest extends PostgresTestBase {

    @Autowired
    private StockService stockService;
    @Autowired
    private ProductRepository productRepository;
    @Autowired
    private StockReservationRepository reservationRepository;

    private Product keyboard;
    private Product mouse;

    @BeforeEach
    void setUp() {
        reservationRepository.deleteAll();
        productRepository.deleteAll();
        keyboard = productRepository.save(new Product("Keyboard", "KB-1", new BigDecimal("1000.00"), 5));
        mouse = productRepository.save(new Product("Mouse", "MS-1", new BigDecimal("500.00"), 1));
    }

    @Test
    void releaseGivesEveryLineBackAndMarksItReleased() {
        stockService.reserve(1L, List.of(new StockItem(keyboard.getId(), 2), new StockItem(mouse.getId(), 1)));

        int released = stockService.release(1L);

        assertThat(released).isEqualTo(2);
        assertThat(stock(keyboard)).isEqualTo(5);
        assertThat(stock(mouse)).isEqualTo(1);
        assertThat(reservationRepository.findByOrderId(1L))
                .allSatisfy(r -> assertThat(r.getStatus()).isEqualTo(ReservationStatus.RELEASED));
    }

    @Test
    void releasingTwiceGivesStockBackOnce() {
        stockService.reserve(2L, List.of(new StockItem(keyboard.getId(), 2)));

        stockService.release(2L);
        int secondTime = stockService.release(2L);

        assertThat(secondTime).isZero();
        assertThat(stock(keyboard)).isEqualTo(5);
    }

    @Test
    void aProductDeletedAfterTheOrderStillGetsItsStockBack() {
        stockService.reserve(3L, List.of(new StockItem(keyboard.getId(), 2)));
        Product deleted = productRepository.findById(keyboard.getId()).orElseThrow();
        deleted.delete();
        productRepository.save(deleted);

        stockService.release(3L);

        assertThat(stock(keyboard)).isEqualTo(5);
    }

    @Test
    void anOrderThatNeverReservedReleasesNothing() {
        assertThat(stockService.release(999L)).isZero();
        assertThat(stock(keyboard)).isEqualTo(5);
    }

    @Test
    void releasingOneOrderLeavesOtherOrdersAlone() {
        stockService.reserve(4L, List.of(new StockItem(keyboard.getId(), 2)));
        stockService.reserve(5L, List.of(new StockItem(keyboard.getId(), 1)));

        stockService.release(4L);

        assertThat(stock(keyboard)).isEqualTo(4);
        assertThat(reservationRepository.findByOrderIdAndStatus(5L, ReservationStatus.RESERVED)).hasSize(1);
    }

    private int stock(Product product) {
        return productRepository.findById(product.getId()).orElseThrow().getStock();
    }
}
