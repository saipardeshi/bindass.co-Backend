package com.bindass.backend.config;

import com.bindass.backend.service.CouponService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** Makes sure the promo code the website advertises actually exists. */
@Component
@RequiredArgsConstructor
@Slf4j
public class CouponSeeder implements ApplicationRunner {

    private final CouponService couponService;

    @Override
    public void run(ApplicationArguments args) {
        try {
            couponService.ensureWelcomeCoupon();
        } catch (Exception e) {
            // a database hiccup must not stop the shop from starting
            log.warn("Could not check the welcome coupon: {}", e.getMessage());
        }
    }
}
