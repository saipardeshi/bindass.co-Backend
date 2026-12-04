package com.bindass.backend.service;

import com.bindass.backend.model.Product;
import com.bindass.backend.model.User;
import com.bindass.backend.repository.ProductRepository;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import com.bindass.backend.dto.request.ReviewRequest;
import com.bindass.backend.exception.BadRequestException;
import com.bindass.backend.exception.ForbiddenException;
import com.bindass.backend.exception.ResourceNotFoundException;
import com.bindass.backend.model.Order;
import com.bindass.backend.model.Review;
import com.bindass.backend.model.enums.OrderStatus;
import com.bindass.backend.model.enums.PaymentStatus;
import com.bindass.backend.repository.OrderRepository;
import com.bindass.backend.repository.ReviewRepository;
import com.bindass.backend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ReviewService {

    private final ReviewRepository  reviewRepository;
    private final OrderRepository   orderRepository;
    private final UserRepository    userRepository;
    private final ProductService    productService;
    private final ProductRepository productRepository;

    // ── Get reviews for a product ────────────────────────────
    public List<Review> getProductReviews(String productId) {
        return reviewRepository.findByProductIdOrderByCreatedAtDesc(productId);
    }

    // ── Create review ────────────────────────────────────────
    public Review createReview(String userEmail, String productId, ReviewRequest req) {
        User author = userRepository.findByEmailIgnoreCase(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        String userId = author.getId();

        // the product must exist (reviews used to be accepted for made-up ids)
        productService.getById(productId);

        if (reviewRepository.existsByUserIdAndProductId(userId, productId)) {
            throw new BadRequestException("You have already reviewed this product");
        }

        Review review = Review.builder()
                // one id per customer + product: MongoDB's unique _id makes a second review impossible,
                // even when two requests arrive at the same instant (the check above alone cannot)
                .id(userId + ":" + productId)
                .createdAt(java.time.LocalDateTime.now()) // auditing skips this when the id is preset
                .userId(userId)
                .authorName(displayName(author.getName()))
                .productId(productId)
                .rating(req.getRating())
                .title(stripHtml(req.getTitle()))
                .comment(stripHtml(req.getComment()))
                .isVerifiedPurchase(hasPurchased(userId, productId))
                .build();

        Review saved;
        try {
            saved = reviewRepository.insert(review);
        } catch (org.springframework.dao.DuplicateKeyException e) {
            throw new BadRequestException("You have already reviewed this product");
        }
        recalculateRating(productId);
        return saved;
    }

    /** "Verified purchase" = a PAID order that was not cancelled/refunded (unpaid or cancelled orders don't count). */
    private boolean hasPurchased(String userId, String productId) {
        return orderRepository
                .findByUserIdOrderByCreatedAtDesc(userId, org.springframework.data.domain.Pageable.unpaged())
                .getContent().stream()
                .filter(o -> o.getPaymentStatus() == PaymentStatus.PAID)
                .filter(o -> o.getStatus() != OrderStatus.CANCELLED && o.getStatus() != OrderStatus.REFUNDED)
                .map(Order::getItems)
                .anyMatch(items -> items.stream().anyMatch(i -> productId.equals(i.getProductId())));
    }

    /** Latest reviews from customers who really bought the item (home page). */
    public List<Map<String, Object>> recent() {
        List<Review> latest = reviewRepository.findTop20ByIsVerifiedPurchaseTrueOrderByCreatedAtDesc().stream()
                .filter(r -> r.getComment() != null && !r.getComment().isBlank())
                .limit(6)
                .toList();
        return withProducts(latest);
    }

    /** Admin moderation list. */
    public List<Map<String, Object>> latestForAdmin() {
        return withProducts(reviewRepository.findTop100ByOrderByCreatedAtDesc());
    }

    /** What the signed-in visitor may do on a product page. {@code userEmail} is null for guests. */
    public Map<String, Object> mine(String userEmail, String productId) {
        Map<String, Object> out = new LinkedHashMap<>();
        User user = userEmail == null ? null : userRepository.findByEmailIgnoreCase(userEmail).orElse(null);
        out.put("signedIn", user != null);
        if (user == null) return out;
        out.put("purchased", hasPurchased(user.getId(), productId));
        reviewRepository.findByUserIdAndProductId(user.getId(), productId)
                .ifPresent(r -> out.put("reviewId", r.getId()));
        return out;
    }

    private List<Map<String, Object>> withProducts(List<Review> reviews) {
        Map<String, Product> products = new HashMap<>();
        productRepository.findAllById(reviews.stream().map(Review::getProductId).distinct().toList())
                .forEach(p -> products.put(p.getId(), p));
        return reviews.stream().map(r -> {
            Product p = products.get(r.getProductId());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", r.getId());
            m.put("rating", r.getRating());
            m.put("title", r.getTitle());
            m.put("comment", r.getComment());
            m.put("authorName", r.getAuthorName() == null ? "Customer" : r.getAuthorName());
            m.put("verifiedPurchase", r.isVerifiedPurchase());
            m.put("createdAt", r.getCreatedAt());
            m.put("productName", p == null ? null : p.getName());
            m.put("productSlug", p == null ? null : p.getSlug());
            return m;
        }).toList();
    }

    /** "Priya Sharma" → "Priya S." (first name and initial only). */
    static String displayName(String name) {
        if (name == null || name.isBlank()) return "Customer";
        String[] parts = name.trim().split("\\s+");
        return parts.length == 1 ? parts[0] : parts[0] + " " + parts[parts.length - 1].substring(0, 1).toUpperCase() + ".";
    }

    // ── Delete review ────────────────────────────────────────
    public void deleteReview(String userEmail, String reviewId) {
        String userId = userRepository.findByEmailIgnoreCase(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"))
                .getId();

        Review review = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new ResourceNotFoundException("Review not found"));

        if (!review.getUserId().equals(userId)) {
            throw new ForbiddenException("You are not allowed to delete this review");
        }

        reviewRepository.delete(review);
        recalculateRating(review.getProductId());
    }

    // ── Admin: delete any review ─────────────────────────────
    public void adminDeleteReview(String reviewId) {
        Review review = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new ResourceNotFoundException("Review not found"));
        reviewRepository.delete(review);
        recalculateRating(review.getProductId());
    }

    /** Account deletion: remove the user's reviews and fix the affected products' ratings. */
    public void deleteAllByUser(String userId) {
        List<Review> mine = reviewRepository.findByUserId(userId);
        if (mine.isEmpty()) return;
        Set<String> productIds = mine.stream().map(Review::getProductId).collect(Collectors.toSet());
        reviewRepository.deleteAll(mine);
        productIds.forEach(this::recalculateRating);
    }

    // ── Recalculate avg rating after add/delete ───────────────
    private void recalculateRating(String productId) {
        List<Review> reviews = reviewRepository.findByProductIdOrderByCreatedAtDesc(productId);
        OptionalDouble avg = reviews.stream().mapToInt(Review::getRating).average();
        double rounded = avg.isPresent() ? Math.round(avg.getAsDouble() * 10.0) / 10.0 : 0.0;
        productService.updateRating(productId, rounded, reviews.size());
    }

    /** Reviews are plain text — drop any markup so it can never be rendered as HTML. */
    static String stripHtml(String s) {
        if (s == null) return null;
        return s.replaceAll("<[^>]*>", "").replace("<", "").replace(">", "").trim();
    }
}
