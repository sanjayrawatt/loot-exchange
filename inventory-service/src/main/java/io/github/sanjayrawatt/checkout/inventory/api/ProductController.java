package io.github.sanjayrawatt.checkout.inventory.api;

import io.github.sanjayrawatt.checkout.inventory.domain.Product;
import io.github.sanjayrawatt.checkout.inventory.domain.ProductRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/products")
public class ProductController {

    public record StockRequest(@NotNull @PositiveOrZero @Max(1_000_000) Integer available) {}

    public record ProductResponse(String productId, int available, int reserved) {
        static ProductResponse from(Product p) {
            return new ProductResponse(p.getProductId(), p.getAvailable(), p.getReserved());
        }
    }

    private final ProductRepository products;

    public ProductController(ProductRepository products) {
        this.products = products;
    }

    @GetMapping("/{productId}")
    public ProductResponse get(@PathVariable String productId) {
        return products.findById(productId)
                .map(ProductResponse::from)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "unknown product " + productId));
    }

    @PutMapping("/{productId}")
    @Transactional
    public ProductResponse setStock(@PathVariable @Size(max = 64) String productId,
                                    @Valid @RequestBody StockRequest request) {
        Product product = products.lockAllInIdOrder(List.of(productId)).stream().findFirst()
                .orElseGet(() -> products.save(new Product(productId, 0)));
        product.setAvailable(request.available());
        return ProductResponse.from(product);
    }
}
