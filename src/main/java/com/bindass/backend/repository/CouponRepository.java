package com.bindass.backend.repository;

import com.bindass.backend.model.Coupon;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface CouponRepository extends MongoRepository<Coupon, String> {
    List<Coupon> findAllByOrderByCreatedAtDesc();
}
