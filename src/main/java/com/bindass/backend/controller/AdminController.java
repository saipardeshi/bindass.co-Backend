package com.bindass.backend.controller;

import com.bindass.backend.dto.response.ApiResponse;
import com.bindass.backend.service.AdminService;
import com.bindass.backend.service.ReviewService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')") // All routes in this controller require ADMIN
public class AdminController {

    private final AdminService  adminService;
    private final ReviewService reviewService;
    private final com.bindass.backend.service.CouponService couponService;

    @GetMapping("/dashboard")
    public ResponseEntity<ApiResponse<Map<String, Object>>> dashboard() {
        return ResponseEntity.ok(
                ApiResponse.ok("Dashboard stats", adminService.getDashboardStats())
        );
    }

    @GetMapping("/revenue-chart")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> revenueChart() {
        return ResponseEntity.ok(
                ApiResponse.ok("Revenue chart", adminService.getRevenueChart())
        );
    }

    @PutMapping("/users/{id}/role")
    public ResponseEntity<ApiResponse<Map<String, Object>>> toggleRole(
            @org.springframework.security.core.annotation.AuthenticationPrincipal
            org.springframework.security.core.userdetails.UserDetails caller,
            @PathVariable String id) {
        return ResponseEntity.ok(
                ApiResponse.ok("Role updated", adminService.toggleUserRole(caller.getUsername(), id))
        );
    }

    // every product, published or not
    @GetMapping("/products")
    public ResponseEntity<ApiResponse<org.springframework.data.domain.Page<com.bindass.backend.model.Product>>> products(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String q) {
        return ResponseEntity.ok(ApiResponse.ok("Products", adminService.listProducts(page, size, q)));
    }

    @GetMapping("/reviews")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> reviews() {
        return ResponseEntity.ok(ApiResponse.ok("Reviews", reviewService.latestForAdmin()));
    }

    @GetMapping("/coupons")
    public ResponseEntity<ApiResponse<List<com.bindass.backend.model.Coupon>>> coupons() {
        return ResponseEntity.ok(ApiResponse.ok("Coupons", couponService.list()));
    }

    @PostMapping("/coupons")
    public ResponseEntity<ApiResponse<com.bindass.backend.model.Coupon>> createCoupon(
            @jakarta.validation.Valid @RequestBody com.bindass.backend.dto.request.CouponRequest request) {
        return ResponseEntity.status(org.springframework.http.HttpStatus.CREATED)
                .body(ApiResponse.ok("Coupon created", couponService.create(request)));
    }

    @PutMapping("/coupons/{code}/active")
    public ResponseEntity<ApiResponse<com.bindass.backend.model.Coupon>> setCouponActive(
            @PathVariable String code, @RequestBody Map<String, Boolean> body) {
        return ResponseEntity.ok(ApiResponse.ok("Coupon updated",
                couponService.setActive(code, Boolean.TRUE.equals(body.get("active")))));
    }

    @DeleteMapping("/reviews/{id}")
    public ResponseEntity<ApiResponse<Void>> deleteReview(@PathVariable String id) {
        reviewService.adminDeleteReview(id);
        return ResponseEntity.ok(ApiResponse.ok("Review removed"));
    }
}