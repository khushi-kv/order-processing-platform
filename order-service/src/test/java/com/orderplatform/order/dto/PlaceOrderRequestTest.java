package com.orderplatform.order.dto;
import com.orderplatform.order.entity.Order;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

/** Checks the request rules directly, without HTTP: each bad input names the field that is wrong. */
class PlaceOrderRequestTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    @Test
    void aNormalOrderIsValid() {
        assertThat(problems(request(line(1L, 2), line(2L, 1)))).isEmpty();
    }

    @Test
    void theSameProductTwiceIsAllowedBecauseTheOrderMergesIt() {
        assertThat(problems(request(line(1L, 2), line(1L, 1)))).isEmpty();
    }

    @Test
    void anOrderNeedsAtLeastOneLine() {
        assertThat(problems(new PlaceOrderRequest(List.of()))).containsExactly("items");
        assertThat(problems(new PlaceOrderRequest(null))).containsExactly("items");
    }

    @Test
    void anOrderCanHaveAtMost50Lines() {
        List<OrderItemRequest> fifty = new ArrayList<>();
        for (long id = 1; id <= PlaceOrderRequest.MAX_ITEMS; id++) {
            fifty.add(line(id, 1));
        }
        assertThat(problems(new PlaceOrderRequest(fifty))).isEmpty();

        fifty.add(line(51L, 1));
        assertThat(problems(new PlaceOrderRequest(fifty))).containsExactly("items");
    }

    @Test
    void eachLineNeedsAPositiveProductId() {
        assertThat(problems(request(line(null, 1)))).containsExactly("items[0].productId");
        assertThat(problems(request(line(0L, 1)))).containsExactly("items[0].productId");
    }

    @Test
    void eachLineNeedsAQuantityFrom1To100() {
        assertThat(problems(request(line(1L, null)))).containsExactly("items[0].quantity");
        assertThat(problems(request(line(1L, 0)))).containsExactly("items[0].quantity");
        assertThat(problems(request(line(1L, Order.MAX_QUANTITY_PER_PRODUCT + 1)))).containsExactly("items[0].quantity");
        assertThat(problems(request(line(1L, Order.MAX_QUANTITY_PER_PRODUCT)))).isEmpty();
    }

    @Test
    void anEmptyLineIsRejected() {
        assertThat(problems(new PlaceOrderRequest(Collections.singletonList(null)))).containsExactly("items[0].<list element>");
    }

    @Test
    void theProblemPointsAtTheWrongLine() {
        assertThat(problems(request(line(1L, 1), line(2L, 0)))).containsExactly("items[1].quantity");
    }

    /** The field path of every broken rule, e.g. "items[0].quantity". */
    private static List<String> problems(PlaceOrderRequest request) {
        return validator.validate(request).stream()
                .map(ConstraintViolation::getPropertyPath)
                .map(Object::toString)
                .toList();
    }

    private static PlaceOrderRequest request(OrderItemRequest... lines) {
        return new PlaceOrderRequest(Arrays.asList(lines));
    }

    private static OrderItemRequest line(Long productId, Integer quantity) {
        return new OrderItemRequest(productId, quantity);
    }
}
