package com.orderplatform.product.service;

import com.orderplatform.product.dto.PageResponse;
import com.orderplatform.product.dto.ProductRequest;
import com.orderplatform.product.dto.ProductResponse;
import com.orderplatform.product.entity.Product;
import com.orderplatform.product.exception.DuplicateResourceException;
import com.orderplatform.product.exception.ResourceNotFoundException;
import com.orderplatform.product.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set; 

/** The catalogue: browse, create, update and soft-delete products. Deleted products act as missing. */
@Service
@RequiredArgsConstructor
public class ProductService {

    /** Only these fields can be sorted on; anything else is a 400, not a strange query. */
    private static final Set<String> SORTABLE = Set.of("id", "name", "price", "createdAt");

    private final ProductRepository productRepository;

    @Transactional(readOnly = true)
    public PageResponse<ProductResponse> list(Pageable pageable) {
        for (Sort.Order order : pageable.getSort()) {
            if (!SORTABLE.contains(order.getProperty())) {
                throw new IllegalArgumentException(
                        "Cannot sort by '" + order.getProperty() + "'; allowed: id, name, price, createdAt");
            }
        }
        return PageResponse.from(productRepository.findByDeletedAtIsNull(pageable).map(ProductResponse::from));
    }

    @Transactional(readOnly = true)
    public ProductResponse get(Long id) {
        return ProductResponse.from(findActive(id));
    }

    @Transactional
    public ProductResponse create(ProductRequest request) {
        String sku = Product.normalizeSku(request.sku());
        if (productRepository.existsBySku(sku)) {
            throw new DuplicateResourceException("SKU " + sku + " already exists");
        }
        Product product = new Product(request.name(), sku, request.price(), request.stock());
        return ProductResponse.from(productRepository.save(product));
    }

    @Transactional
    public ProductResponse update(Long id, ProductRequest request) {
        Product product = findActive(id);
        String sku = Product.normalizeSku(request.sku());
        if (productRepository.existsBySkuAndIdNot(sku, id)) {
            throw new DuplicateResourceException("SKU " + sku + " already exists");
        }
        product.update(request.name(), sku, request.price(), request.stock());
        // flush now so a clash (same SKU at the same moment, or a reservation that changed the
        // row) is reported here as 409 rather than after the response is built
        productRepository.saveAndFlush(product);
        return ProductResponse.from(product);
    }

    @Transactional
    public void delete(Long id) {
        findActive(id).delete();
    }
    private Product findActive(Long id) {
        return productRepository.findByIdAndDeletedAtIsNull(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product " + id + " not found"));
    }
}