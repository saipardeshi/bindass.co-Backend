package com.bindass.backend.service;

import com.bindass.backend.dto.request.CouponRequest;
import com.bindass.backend.exception.BadRequestException;
import com.bindass.backend.model.Coupon;
import com.bindass.backend.model.CouponRedemption;
import com.bindass.backend.model.enums.OrderStatus;
import com.bindass.backend.model.enums.PaymentStatus;
import com.bindass.backend.repository.CouponRepository;
import com.bindass.backend.repository.OrderRepository;
import com.mongodb.client.result.UpdateResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.UpdateDefinition;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CouponServiceTest {

    @Mock CouponRepository couponRepository;
    @Mock OrderRepository  orderRepository;
    @Mock MongoTemplate    mongoTemplate;
    @InjectMocks CouponService service;

    Coupon welcome;

    @BeforeEach
    void setUp() {
        welcome = Coupon.builder().code("BINDASS10").type(Coupon.Type.PERCENT).value(10)
                .firstOrderOnly(true).oncePerUser(true).build();
        when(couponRepository.findById("BINDASS10")).thenReturn(Optional.of(welcome));
    }

    private String refusal(String code, double subtotal) {
        return assertThrows(BadRequestException.class, () -> service.apply(code, "u1", subtotal)).getMessage();
    }

    @Test
    void welcomeCode_takesTenPercent_roundedDownToRupees_caseInsensitively() {
        CouponService.Applied a = service.apply("  bindass10 ", "u1", 2699);
        assertEquals("BINDASS10", a.code());
        assertEquals(269, a.discount()); // 269.9 → 269
        assertEquals("10% off your first order", a.label());
    }

    @Test
    void discount_respectsCap_andNeverExceedsTheGoods() {
        Coupon capped = Coupon.builder().type(Coupon.Type.PERCENT).value(50).maxDiscount(200.0).build();
        assertEquals(200, CouponService.discountFor(capped, 3000));
        Coupon flat = Coupon.builder().type(Coupon.Type.FLAT).value(500).build();
        assertEquals(300, CouponService.discountFor(flat, 300));
    }

    @Test
    void unknownInactiveAndExpiredCodes_areRefused() {
        assertTrue(refusal("NOPE", 2000).contains("isn't valid"));
        welcome.setActive(false);
        assertTrue(refusal("BINDASS10", 2000).contains("isn't valid"));
        welcome.setActive(true);
        welcome.setExpiresAt(LocalDateTime.now().minusDays(1));
        assertTrue(refusal("BINDASS10", 2000).contains("expired"));
    }

    @Test
    void minimumSubtotal_andUsageLimit_areEnforced() {
        welcome.setMinSubtotal(3000);
        assertTrue(refusal("BINDASS10", 2500).contains("500 more"));
        welcome.setMinSubtotal(0);
        welcome.setUsageLimit(5);
        welcome.setUsedCount(5);
        assertTrue(refusal("BINDASS10", 2500).contains("fully claimed"));
    }

    @Test
    void firstOrderOnly_refusesAPaidCustomer_andACashCustomer() {
        when(orderRepository.existsByUserIdAndPaymentStatus("u1", PaymentStatus.PAID)).thenReturn(true);
        assertTrue(refusal("BINDASS10", 2000).contains("first order"));

        when(orderRepository.existsByUserIdAndPaymentStatus("u1", PaymentStatus.PAID)).thenReturn(false);
        when(orderRepository.existsByUserIdAndPaymentMethodAndStatusNot("u1", "cod", OrderStatus.CANCELLED)).thenReturn(true);
        assertTrue(refusal("BINDASS10", 2000).contains("first order"));
    }

    @Test
    void aCodeAlreadyUsedByThisCustomer_isRefused() {
        when(mongoTemplate.findById("BINDASS10:u1", CouponRedemption.class)).thenReturn(new CouponRedemption());
        assertTrue(refusal("BINDASS10", 2000).contains("already used"));
    }

    @Test
    void redeem_usesAFixedIdPerCustomer_soASecondRedemptionLoses() {
        when(mongoTemplate.updateFirst(any(Query.class), any(UpdateDefinition.class), eq(Coupon.class)))
                .thenReturn(UpdateResult.acknowledged(1, 1L, null));
        assertTrue(service.redeem("bindass10", "u1", "o1"));
        ArgumentCaptor<CouponRedemption> saved = ArgumentCaptor.forClass(CouponRedemption.class);
        verify(mongoTemplate).insert(saved.capture());
        assertEquals("BINDASS10:u1", saved.getValue().getId());

        when(mongoTemplate.insert(any(CouponRedemption.class))).thenThrow(new DuplicateKeyException("dup"));
        assertFalse(service.redeem("BINDASS10", "u1", "o2"));
    }

    @Test
    void redeem_whenTheLastUseWasJustTaken_leavesNoRecordBehind() {
        welcome.setUsageLimit(1);
        when(mongoTemplate.updateFirst(any(Query.class), any(UpdateDefinition.class), eq(Coupon.class)))
                .thenReturn(UpdateResult.acknowledged(0, 0L, null));
        assertFalse(service.redeem("BINDASS10", "u1", "o1"));
        verify(mongoTemplate).remove(any(Query.class), eq(CouponRedemption.class));
    }

    @Test
    void adminCreate_validates_andForcesOncePerUserForFirstOrderCodes() {
        CouponRequest r = new CouponRequest();
        r.setCode("a!"); r.setType("PERCENT"); r.setValue(10.0);
        assertThrows(BadRequestException.class, () -> service.create(r));
        r.setCode("diwali20"); r.setValue(95.0);
        assertThrows(BadRequestException.class, () -> service.create(r));
        r.setValue(20.0); r.setFirstOrderOnly(true);
        when(couponRepository.save(any(Coupon.class))).thenAnswer(i -> i.getArgument(0));
        Coupon c = service.create(r);
        assertEquals("DIWALI20", c.getCode());
        assertTrue(c.isOncePerUser());
    }

    @Test
    void welcomeCoupon_isCreatedOnlyIfMissing() {
        when(couponRepository.existsById("BINDASS10")).thenReturn(true);
        service.ensureWelcomeCoupon();
        verify(couponRepository, never()).save(any());
    }
}
