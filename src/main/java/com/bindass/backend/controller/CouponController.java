package com.bindass.backend.controller;

import com.bindass.backend.dto.request.CouponCheckRequest;
import com.bindass.backend.dto.response.ApiResponse;
import com.bindass.backend.service.OrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Signed-in customers only (first-order rules need to know who is asking). */
@RestController
@RequestMapping("/api/coupons")
@RequiredArgsConstructor
public class CouponController {

    private final OrderService orderService;

    @PostMapping("/validate")
    public ResponseEntity<ApiResponse<Map<String, Object>>> validate(
            @AuthenticationPrincipal UserDetails user,
            @Valid @RequestBody CouponCheckRequest request) {
        Map<String, Object> quote = orderService.quote(user.getUsername(), request.getCode(), request.getItems());
        return ResponseEntity.ok(ApiResponse.ok("Code applied", quote));
    }
}
