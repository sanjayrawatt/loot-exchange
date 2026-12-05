package io.github.sanjayrawatt.checkout.order.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.util.List;

public record PlaceOrderRequest(
        @NotBlank @Size(max = 64) String customerId,
        @NotEmpty @Size(max = 50) List<@Valid @NotNull Item> items) {

    public static final long MAX_UNIT_PRICE_PAISE = 1_00_00_000_00L;

    public record Item(
            @NotBlank @Size(max = 64) String productId,
            @NotNull @Min(1) @Max(1000) Integer quantity,
            @NotNull @PositiveOrZero @Max(MAX_UNIT_PRICE_PAISE) Long unitPricePaise) {
    }
}
