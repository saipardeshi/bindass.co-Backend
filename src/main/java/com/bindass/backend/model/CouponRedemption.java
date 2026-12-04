package com.bindass.backend.model;

import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;

/**
 * One use of a promo code. For once-per-customer codes the id is "CODE:userId": MongoDB's built-in
 * unique _id then guarantees a customer can't redeem twice, even with two orders at the same instant.
 */
@Document(collection = "coupon_redemptions")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CouponRedemption {
    @Id
    private String id;
    private String code;
    private String userId;
    private String orderId;
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();
}
