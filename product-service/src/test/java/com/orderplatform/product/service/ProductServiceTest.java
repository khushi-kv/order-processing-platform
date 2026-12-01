package com.orderplatform.product.service;
import com.orderplatform.product.dto.ProductRequest;
import com.orderplatform.product.entity.Product;
import com.orderplatform.product.exception.DuplicateResourceException;
import com.orderplatform.product.exception.ResourceNotFoundException;
import com.orderplatform.product.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Catalogue rules with the database mocked. */
@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    @Mock
    private ProductRepository productRepository;

    @InjectMocks
    private ProductService productService;

    private static final ProductRequest KEYBOARD =
            new ProductRequest("Keyboard", " kb-100 ", new BigDecimal("1000.00"), 5);

    @Test
    void createStoresTheSkuUpperCased() {
        when(productRepository.existsBySku("KB-100")).thenReturn(false);
        when(productRepository.save(any(Product.class))).thenAnswer(call -> call.getArgument(0));

        var created = productService.create(KEYBOARD);

        assertThat(created.sku()).isEqualTo("KB-100");
        assertThat(created.stock()).isEqualTo(5);
    }

    @Test
    void createRefusesATakenSku() {
        when(productRepository.existsBySku("KB-100")).thenReturn(true);

        assertThatThrownBy(() -> productService.create(KEYBOARD))
                .isInstanceOf(DuplicateResourceException.class)
                .hasMessageContaining("KB-100");
        verify(productRepository, never()).save(any());
    }

    @Test
    void getOfAMissingOrDeletedProductIsNotFound() {
        when(productRepository.findByIdAndDeletedAtIsNull(9L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> productService.get(9L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Product 9 not found");
    }

    @Test
    void updateChangesTheFields() {
        Product product = new Product("Old", "KB-100", new BigDecimal("10.00"), 1);
        when(productRepository.findByIdAndDeletedAtIsNull(1L)).thenReturn(Optional.of(product));
        when(productRepository.existsBySkuAndIdNot("KB-100", 1L)).thenReturn(false);

        var updated = productService.update(1L, KEYBOARD);

        assertThat(updated.name()).isEqualTo("Keyboard");
        assertThat(updated.price()).isEqualByComparingTo("1000.00");
        assertThat(updated.stock()).isEqualTo(5);
    }

    @Test
    void updateRefusesASkuUsedByAnotherProduct() {
        Product product = new Product("Old", "OLD-1", new BigDecimal("10.00"), 1);
        when(productRepository.findByIdAndDeletedAtIsNull(1L)).thenReturn(Optional.of(product));
        when(productRepository.existsBySkuAndIdNot("KB-100", 1L)).thenReturn(true);

        assertThatThrownBy(() -> productService.update(1L, KEYBOARD))
                .isInstanceOf(DuplicateResourceException.class);
        assertThat(product.getSku()).isEqualTo("OLD-1");
    }

    @Test
    void deleteHidesTheProduct() {
        Product product = new Product("Keyboard", "KB-100", new BigDecimal("10.00"), 1);
        when(productRepository.findByIdAndDeletedAtIsNull(1L)).thenReturn(Optional.of(product));

        productService.delete(1L);

        assertThat(product.isDeleted()).isTrue();
    }

    @Test
    void listAllowsWhitelistedSorts() {
        var pageable = PageRequest.of(0, 20, Sort.by("price"));
        when(productRepository.findByDeletedAtIsNull(pageable)).thenReturn(new PageImpl<>(List.of(), pageable, 0));

        var page = productService.list(pageable);

        assertThat(page.content()).isEmpty();
        assertThat(page.size()).isEqualTo(20);
    }

    @Test
    void listRefusesOtherSorts() {
        var pageable = PageRequest.of(0, 20, Sort.by("version"));

        assertThatThrownBy(() -> productService.list(pageable))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Cannot sort by 'version'");
        verifyNoInteractions(productRepository);
    }
}