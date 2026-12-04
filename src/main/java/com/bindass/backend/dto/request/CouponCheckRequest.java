package com.bindass.backend.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/** "What would this code take off my cart?" Prices come from the database, never from the browser. */
@Data
public class CouponCheckRequest {
    @NotBlank(message = "Enter a promo code")
    @Size(max = 30, message = "That promo code isn't valid")
    private String code;

    @NotEmpty(message = "Your cart is empty")
    @Size(max = 20, message = "An order can have at most 20 lines")
    private List<OrderRequest.@Valid OrderItemRequest> items;
}
