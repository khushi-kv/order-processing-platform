package com.orderplatform.product.service;

import com.orderplatform.product.dto.ReservationResult;
import com.orderplatform.product.dto.StockItem;
import com.orderplatform.product.repository.ProductRepository;
import com.orderplatform.product.repository.StockReservationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The retry rule on its own: a @Version clash is tried again, up to MAX_ATTEMPTS (10) times, for reserve and release. */
class StockServiceRetryTest {

    private final TransactionTemplate transactions = mock(TransactionTemplate.class);
    private final StockService stockService = new StockService(
            mock(ProductRepository.class), mock(StockReservationRepository.class), transactions);

    private static final List<StockItem> ITEMS = List.of(new StockItem(1L, 1));
    private static final ObjectOptimisticLockingFailureException CLASH =
            new ObjectOptimisticLockingFailureException("Product", 1L);

    @Test
    void aClashIsRetriedAndThenSucceeds() {
        var ok = new ReservationResult(1L, List.of(), BigDecimal.ZERO);
        when(transactions.execute(any())).thenThrow(CLASH).thenThrow(CLASH).thenReturn(ok);

        assertThat(stockService.reserve(1L, ITEMS)).isEqualTo(ok);
        verify(transactions, times(3)).execute(any());
    }

    @Test
    void releaseIsRetriedTheSameWay() {
        when(transactions.execute(any())).thenThrow(CLASH).thenReturn(2);

        assertThat(stockService.release(1L)).isEqualTo(2);
        verify(transactions, times(2)).execute(any());
    }

    @Test
    void afterTooManyClashesItGivesUp() {
        when(transactions.execute(any())).thenThrow(CLASH);

        assertThatThrownBy(() -> stockService.reserve(1L, ITEMS)).isSameAs(CLASH);
        verify(transactions, times(StockService.MAX_ATTEMPTS)).execute(any());
    }
}
