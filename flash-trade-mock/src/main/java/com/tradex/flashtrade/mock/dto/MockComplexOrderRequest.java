package com.tradex.flashtrade.mock.dto;

import java.math.BigDecimal;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

public record MockComplexOrderRequest(
        @NotBlank String type,
        @Valid @NotNull ComplexOrderLeg triggerOrder,
        @Valid @NotEmpty List<ComplexOrderLeg> orders
) {
    public record ComplexOrderLeg(
            String orderType,
            BigDecimal price,
            String priceEffect,
            String timeInForce,
            @Valid @NotEmpty List<ComplexLeg> legs
    ) {
    }

    public record ComplexLeg(
            @NotBlank String instrumentType,
            @NotBlank String symbol,
            @NotBlank String action,
            @NotNull Integer quantity
    ) {
    }
}
