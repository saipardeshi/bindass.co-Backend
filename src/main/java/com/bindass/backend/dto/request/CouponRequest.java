package com.bindass.backend.dto.request;

import jakarta.validation.constraints.*;
import lombok.Data;

import java.time.LocalDateTime;

/** Admin: create a promo code. */
@Data
public class CouponRequest {
    @NotBlank(message = "Code is required")
    private String code;

    @NotBlank(message = "Type is required")
    @Pattern(regexp = "(?i)percent|flat", message = "Type must be PERCENT or FLAT")
    private String type;

    @NotNull(message = "Value is required")
    @Positive(message = "Value must be positive")
    private Double value;

    @PositiveOrZero(message = "Minimum order cannot be negative")
    private Double minSubtotal;

    @Positive(message = "Maximum discount must be positive")
    private Double maxDiscount;

    private boolean firstOrderOnly;
    private boolean oncePerUser;

    @Positive(message = "Usage limit must be positive")
    private Integer usageLimit;

    private LocalDateTime expiresAt;
}
