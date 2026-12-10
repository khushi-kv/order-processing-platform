package com.orderplatform.product.service;

import com.orderplatform.product.dto.StockItem;
import com.orderplatform.product.entity.Product;
import com.orderplatform.product.exception.InsufficientStockException;
import com.orderplatform.product.repository.ProductRepository;
import com.orderplatform.product.repository.StockReservationRepository;
import com.orderplatform.product.support.PostgresTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Reserving against a real database: all or nothing, frozen prices, safe to repeat. */
class StockServiceReserveTest extends PostgresTestBase {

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
    void reservesEveryLineWithItsPriceAndTheTotal() {
        var result = stockService.reserve(1L, List.of(new StockItem(keyboard.getId(), 2), new StockItem(mouse.getId(), 1)));

        assertThat(result.total()).isEqualByComparingTo("2500.00");
        assertThat(result.lines()).hasSize(2);
        assertThat(stock(keyboard)).isEqualTo(3);
        assertThat(stock(mouse)).isZero();
        assertThat(reservationRepository.findByOrderId(1L)).hasSize(2);
    }

    @Test
    void oneShortLineMeansNothingIsTaken() {
        assertThatThrownBy(() -> stockService.reserve(2L,
                List.of(new StockItem(keyboard.getId(), 2), new StockItem(mouse.getId(), 2))))
                .isInstanceOf(InsufficientStockException.class);

        assertThat(stock(keyboard)).isEqualTo(5);
        assertThat(stock(mouse)).isEqualTo(1);
        assertThat(reservationRepository.findByOrderId(2L)).isEmpty();
    }

    @Test
    void reservingTheSameOrderTwiceTakesStockOnce() {
        var first = stockService.reserve(3L, List.of(new StockItem(keyboard.getId(), 2)));
        var second = stockService.reserve(3L, List.of(new StockItem(keyboard.getId(), 2)));

        assertThat(second).isEqualTo(first);
        assertThat(stock(keyboard)).isEqualTo(3);
    }

    @Test
    void theSameProductTwiceInOneOrderIsMerged() {
        var result = stockService.reserve(4L, List.of(new StockItem(keyboard.getId(), 2), new StockItem(keyboard.getId(), 1)));

        assertThat(result.lines()).singleElement().satisfies(line -> assertThat(line.quantity()).isEqualTo(3));
        assertThat(stock(keyboard)).isEqualTo(2);
    }

    @Test
    void thePriceIsFrozenAtReservationTime() {
        stockService.reserve(5L, List.of(new StockItem(keyboard.getId(), 1)));

        Product changed = productRepository.findById(keyboard.getId()).orElseThrow();
        changed.update(changed.getName(), changed.getSku(), new BigDecimal("9999.00"), changed.getStock());
        productRepository.save(changed);

        assertThat(reservationRepository.findByOrderId(5L).getFirst().getUnitPrice()).isEqualByComparingTo("1000.00");
    }

    @Test
    void missingOrDeletedProductsCannotBeReserved() {
        Product deleted = productRepository.findById(mouse.getId()).orElseThrow();
        deleted.delete();
        productRepository.save(deleted);

        assertThatThrownBy(() -> stockService.reserve(6L, List.of(new StockItem(999_999L, 1))))
                .isInstanceOf(InsufficientStockException.class);
        assertThatThrownBy(() -> stockService.reserve(6L, List.of(new StockItem(mouse.getId(), 1))))
                .isInstanceOf(InsufficientStockException.class);
    }

    @Test
    void emptyOrdersAndBadQuantitiesAreRefused() {
        assertThatThrownBy(() -> stockService.reserve(7L, List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> stockService.reserve(7L, List.of(new StockItem(keyboard.getId(), 0))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private int stock(Product product) {
        return productRepository.findById(product.getId()).orElseThrow().getStock();
    }
}
