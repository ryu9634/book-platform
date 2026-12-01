package com.ryu.ebook.user.coupon.controller;

import com.ryu.ebook.global.common.ApiResponse;
import com.ryu.ebook.user.coupon.dto.CouponResponse;
import com.ryu.ebook.user.coupon.dto.MyCouponResponse;
import com.ryu.ebook.user.coupon.service.CouponService;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/coupons")
public class CouponApiController {

    private final CouponService couponService;

    // 지금 받을 수 있는 쿠폰(이미 받은 쿠폰 제외)
    @GetMapping
    public ApiResponse<List<CouponResponse>> issuable(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok(couponService.issuable(Long.valueOf(jwt.getSubject())));
    }

    @GetMapping("/my")
    public ApiResponse<List<MyCouponResponse>> myCoupons(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok(couponService.myCoupons(Long.valueOf(jwt.getSubject())));
    }

    @PostMapping("/{couponId}/issue")
    public ResponseEntity<ApiResponse<Map<String, Long>>> issue(@AuthenticationPrincipal Jwt jwt,
            @PathVariable Long couponId) {
        Long memberCouponId = couponService.issue(Long.valueOf(jwt.getSubject()), couponId);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(Map.of("memberCouponId", memberCouponId)));
    }
}
