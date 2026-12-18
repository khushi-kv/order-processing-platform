package com.orderplatform.order.service;

import com.orderplatform.order.dto.OrderItemRequest;
import com.orderplatform.order.dto.OrderItemResponse;
import com.orderplatform.order.dto.PlaceOrderRequest;
import com.orderplatform.order.entity.Order;
import com.orderplatform.order.entity.OrderStatus;
import com.orderplatform.order.event.OrderCreatedEvent;
import com.orderplatform.order.exception.InvalidOrderStateException;
import com.orderplatform.order.exception.ResourceNotFoundException;
import com.orderplatform.order.repository.OrderRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Order rules with the database mocked. */
@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    private static final Long USER = 7L;
    private static final String KEY = "key-1";

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private ApplicationEventPublisher events;

    @Spy
    private TransactionTemplate transactionTemplate = new TransactionTemplate(mock(PlatformTransactionManager.class));

    @InjectMocks
    private OrderService orderService;

    @Test
    void placeSavesACreatedOrderForTheUserWithDuplicatesMergedAndNoPrices() {
        when(orderRepository.saveAndFlush(any(Order.class))).thenAnswer(call -> call.getArgument(0));

        var placed = orderService.place(USER, KEY, request(
                new OrderItemRequest(1L, 2), new OrderItemRequest(2L, 1), new OrderItemRequest(1L, 1)));

        assertThat(placed.userId()).isEqualTo(USER);
        assertThat(placed.status()).isEqualTo(OrderStatus.CREATED);
        assertThat(placed.totalAmount()).isNull();
        assertThat(placed.items()).containsExactly(
                new OrderItemResponse(1L, 3, null), new OrderItemResponse(2L, 1, null));
    }

    @Test
    void placeAnnouncesTheOrderWithMergedItems() {
        when(orderRepository.saveAndFlush(any(Order.class))).thenAnswer(call -> call.getArgument(0));

        orderService.place(USER, KEY, request(new OrderItemRequest(1L, 2), new OrderItemRequest(1L, 1)));

        var announced = ArgumentCaptor.forClass(OrderCreatedEvent.class);
        verify(events).publishEvent(announced.capture());
        assertThat(announced.getValue().userId()).isEqualTo(USER);
        assertThat(announced.getValue().items()).containsExactly(new OrderCreatedEvent.Item(1L, 3));
        assertThat(announced.getValue().eventId()).isNotNull();
        assertThat(announced.getValue().correlationId()).isNotBlank();
        assertThat(announced.getValue().occurredAt()).isNotNull();
    }

    @Test
    void placeSavesNothingWhenMergedLinesExceedTheLimit() {
        var tooMany = request(new OrderItemRequest(1L, 60), new OrderItemRequest(1L, 41));

        assertThatThrownBy(() -> orderService.place(USER, KEY, tooMany))
                .isInstanceOf(IllegalArgumentException.class);
        verify(orderRepository, never()).saveAndFlush(any());
    }

    @Test
    void aSaveErrorThatIsNotARepeatedKeyIsNotHidden() {
        var broken = new DataIntegrityViolationException("some other rule");
        when(orderRepository.saveAndFlush(any(Order.class))).thenThrow(broken);

        var request = request(new OrderItemRequest(1L, 1));
        assertThatThrownBy(() -> orderService.place(USER, KEY, request)).isSameAs(broken);
        verifyNoInteractions(events);
    }

    @Test
    void getReturnsTheUsersOwnOrder() {
        when(orderRepository.findByIdAndUserId(12L, USER)).thenReturn(Optional.of(order()));

        assertThat(orderService.get(USER, 12L).items()).containsExactly(new OrderItemResponse(1L, 2, null));
    }

    @Test
    void aMissingOrSomeoneElsesOrderIsNotFound() {
        when(orderRepository.findByIdAndUserId(12L, USER)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> orderService.get(USER, 12L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Order 12 not found");
        assertThatThrownBy(() -> orderService.cancel(USER, 12L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Order 12 not found");
        verify(orderRepository, never()).saveAndFlush(any());
    }

    @Test
    void listMineIsAlwaysNewestFirstWhateverSortIsAsked() {
        var newestFirst = PageRequest.of(1, 5, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        when(orderRepository.findByUserId(USER, newestFirst))
                .thenReturn(new PageImpl<>(List.of(order()), newestFirst, 6));

        var page = orderService.listMine(USER, PageRequest.of(1, 5, Sort.by("status")));

        assertThat(page.content()).hasSize(1);
        assertThat(page.page()).isEqualTo(1);
        assertThat(page.totalElements()).isEqualTo(6);
    }

    @Test
    void cancelMarksTheOrderCancelledAndSaysWhy() {
        Order order = order();
        when(orderRepository.findByIdAndUserId(12L, USER)).thenReturn(Optional.of(order));
        when(orderRepository.saveAndFlush(order)).thenReturn(order);

        var cancelled = orderService.cancel(USER, 12L);

        assertThat(cancelled.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(cancelled.cancelReason()).isEqualTo("Cancelled by customer");
    }

    @Test
    void cancellingTwiceIsRefused() {
        Order order = order();
        order.cancel("Out of stock");
        when(orderRepository.findByIdAndUserId(12L, USER)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> orderService.cancel(USER, 12L))
                .isInstanceOf(InvalidOrderStateException.class);
        assertThat(order.getCancelReason()).isEqualTo("Out of stock");
        verify(orderRepository, never()).saveAndFlush(any());
    }

    private static PlaceOrderRequest request(OrderItemRequest... items) {
        return new PlaceOrderRequest(List.of(items));
    }

    private static Order order() {
        Order order = new Order(USER, KEY);
        order.addItem(1L, 2);
        return order;
    }
}
