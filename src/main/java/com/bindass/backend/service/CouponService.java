package com.bindass.backend.service;

import com.bindass.backend.dto.request.CouponRequest;
import com.bindass.backend.exception.BadRequestException;
import com.bindass.backend.exception.ResourceNotFoundException;
import com.bindass.backend.model.Coupon;
import com.bindass.backend.model.CouponRedemption;
import com.bindass.backend.model.enums.OrderStatus;
import com.bindass.backend.model.enums.PaymentStatus;
import com.bindass.backend.repository.CouponRepository;
import com.bindass.backend.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/**
 * Promo codes. The server is the only place a discount is calculated — the browser just shows what
 * this returns. A code is checked when applied AND again when the order is placed, and is "redeemed"
 * only once money is committed (payment verified, or a cash-on-delivery order placed).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CouponService {

    public static final String WELCOME_CODE = "BINDASS10"; // advertised by the sign-up popup

    private final CouponRepository couponRepository;
    private final OrderRepository  orderRepository;
    private final MongoTemplate    mongoTemplate;

    /** A code that passed every check, and what it takes off in rupees. */
    public record Applied(String code, double discount, String label) {}

    public static String normalise(String code) {
        return code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
    }

    /** @throws BadRequestException with a message meant for the customer */
    public Applied apply(String rawCode, String userId, double subtotal) {
        String code = normalise(rawCode);
        Coupon c = couponRepository.findById(code).orElse(null);
        if (c == null || !c.isActive()) throw new BadRequestException("That promo code isn't valid");
        if (c.getExpiresAt() != null && c.getExpiresAt().isBefore(LocalDateTime.now())) {
            throw new BadRequestException("That promo code has expired");
        }
        if (subtotal < c.getMinSubtotal()) {
            throw new BadRequestException("Add ₹" + (long) Math.ceil(c.getMinSubtotal() - subtotal) + " more to use " + code);
        }
        if (c.getUsageLimit() != null && c.getUsedCount() >= c.getUsageLimit()) {
            throw new BadRequestException("That promo code has been fully claimed");
        }
        if (c.isFirstOrderOnly() && hasOrderedBefore(userId)) {
            throw new BadRequestException(code + " is only for your first order");
        }
        if (c.isOncePerUser() && mongoTemplate.findById(code + ":" + userId, CouponRedemption.class) != null) {
            throw new BadRequestException("You have already used " + code);
        }
        return new Applied(code, discountFor(c, subtotal), describe(c));
    }

    /** Rounded down to whole rupees, capped, and never more than the goods themselves. */
    static double discountFor(Coupon c, double subtotal) {
        double d = c.getType() == Coupon.Type.PERCENT ? Math.floor(subtotal * c.getValue() / 100.0) : c.getValue();
        if (c.getMaxDiscount() != null) d = Math.min(d, c.getMaxDiscount());
        return Math.max(0, Math.min(d, subtotal));
    }

    static String describe(Coupon c) {
        String what = c.getType() == Coupon.Type.PERCENT
                ? trim(c.getValue()) + "% off" : "₹" + trim(c.getValue()) + " off";
        return c.isFirstOrderOnly() ? what + " your first order" : what;
    }

    private static String trim(double v) {
        return v == Math.floor(v) ? String.valueOf((long) v) : String.valueOf(v);
    }

    /** An order counts once money is committed: paid online, or a cash-on-delivery order not cancelled. */
    private boolean hasOrderedBefore(String userId) {
        return orderRepository.existsByUserIdAndPaymentStatus(userId, PaymentStatus.PAID)
                || orderRepository.existsByUserIdAndPaymentMethodAndStatusNot(userId, "cod", OrderStatus.CANCELLED);
    }

    /**
     * Records that an order used a code. Atomic: for once-per-customer codes the second caller loses.
     *
     * @return false if the code could not be redeemed (already used by this customer, or used up)
     */
    public boolean redeem(String rawCode, String userId, String orderId) {
        String code = normalise(rawCode);
        Coupon c = couponRepository.findById(code).orElse(null);
        if (c == null) return false;

        String id = c.isOncePerUser() ? code + ":" + userId : code + ":" + userId + ":" + orderId;
        try {
            mongoTemplate.insert(CouponRedemption.builder().id(id).code(code).userId(userId).orderId(orderId).build());
        } catch (DuplicateKeyException e) {
            return false;
        }

        Query q = new Query(Criteria.where("_id").is(code));
        if (c.getUsageLimit() != null) q.addCriteria(Criteria.where("usedCount").lt(c.getUsageLimit()));
        if (mongoTemplate.updateFirst(q, new Update().inc("usedCount", 1), Coupon.class).getModifiedCount() == 0) {
            mongoTemplate.remove(new Query(Criteria.where("_id").is(id)), CouponRedemption.class);
            return false;
        }
        return true;
    }

    /** A cancelled order gives the code back to the customer. */
    public void release(String orderId) {
        CouponRedemption r = mongoTemplate.findAndRemove(
                new Query(Criteria.where("orderId").is(orderId)), CouponRedemption.class);
        if (r != null) {
            mongoTemplate.updateFirst(new Query(Criteria.where("_id").is(r.getCode()).and("usedCount").gt(0)),
                    new Update().inc("usedCount", -1), Coupon.class);
        }
    }

    // ── admin ────────────────────────────────────────────────

    public List<Coupon> list() {
        return couponRepository.findAllByOrderByCreatedAtDesc();
    }

    public Coupon create(CouponRequest req) {
        String code = normalise(req.getCode());
        if (!code.matches("[A-Z0-9]{3,20}")) {
            throw new BadRequestException("Code must be 3–20 letters or digits");
        }
        if (couponRepository.existsById(code)) throw new BadRequestException(code + " already exists");
        Coupon.Type type = Coupon.Type.valueOf(req.getType().trim().toUpperCase(Locale.ROOT));
        if (type == Coupon.Type.PERCENT && req.getValue() > 90) {
            throw new BadRequestException("A percentage discount can be at most 90");
        }
        return couponRepository.save(Coupon.builder()
                .code(code)
                .type(type)
                .value(req.getValue())
                .minSubtotal(req.getMinSubtotal() == null ? 0 : req.getMinSubtotal())
                .maxDiscount(req.getMaxDiscount())
                .firstOrderOnly(req.isFirstOrderOnly())
                .oncePerUser(req.isFirstOrderOnly() || req.isOncePerUser())
                .usageLimit(req.getUsageLimit())
                .expiresAt(req.getExpiresAt())
                .build());
    }

    public Coupon setActive(String rawCode, boolean active) {
        Coupon c = couponRepository.findById(normalise(rawCode))
                .orElseThrow(() -> new ResourceNotFoundException("Coupon not found"));
        c.setActive(active);
        return couponRepository.save(c);
    }

    /** Creates the advertised welcome code if it doesn't exist. Never overwrites an admin's changes. */
    public void ensureWelcomeCoupon() {
        if (couponRepository.existsById(WELCOME_CODE)) return;
        couponRepository.save(Coupon.builder()
                .code(WELCOME_CODE)
                .type(Coupon.Type.PERCENT)
                .value(10)
                .firstOrderOnly(true)
                .oncePerUser(true)
                .build());
        log.info("Created the {} welcome coupon", WELCOME_CODE);
    }
}
