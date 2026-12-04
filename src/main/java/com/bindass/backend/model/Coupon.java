package com.bindass.backend.model;

import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;

/** A promo code. The code itself is the document id, so two coupons can never share a code. */
@Document(collection = "coupons")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Coupon {

    public enum Type { PERCENT, FLAT }

    @Id
    private String code; // upper case, e.g. BINDASS10

    private Type type;
    private double value;          // percent (10 = 10%) or rupees
    private double minSubtotal;    // 0 = no minimum
    private Double maxDiscount;    // cap for percent codes, null = no cap
    private boolean firstOrderOnly;
    private boolean oncePerUser;
    private Integer usageLimit;    // total uses across all customers, null = unlimited
    private int usedCount;

    @Builder.Default
    private boolean active = true;

    private LocalDateTime expiresAt; // null = never

    // not @CreatedDate: auditing treats a document with a preset id as "not new" and would leave it empty
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();
}
