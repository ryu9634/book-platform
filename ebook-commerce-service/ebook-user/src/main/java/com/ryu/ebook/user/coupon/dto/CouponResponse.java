package com.ryu.ebook.user.coupon.dto;

import com.ryu.ebook.coupon.domain.Coupon;
import com.ryu.ebook.coupon.domain.DiscountType;
import java.time.LocalDateTime;

// 받을 수 있는 쿠폰. remaining은 남은 수량이고 수량 제한이 없으면 null입니다.
public record CouponResponse(Long couponId, String name, DiscountType discountType, long discountValue,
        long minOrderAmount, Long maxDiscountAmount, LocalDateTime validTo, Integer remaining) {

    public static CouponResponse from(Coupon coupon) {
        return new CouponResponse(coupon.getId(), coupon.getName(), coupon.getDiscountType(), coupon.getDiscountValue(),
                coupon.getMinOrderAmount(), coupon.getMaxDiscountAmount(), coupon.getValidTo(),
                coupon.getIssueLimit() == null ? null : coupon.getIssueLimit() - coupon.getIssuedCount());
    }

    public String discountLabel() {
        return CouponLabels.discount(discountType, discountValue, maxDiscountAmount);
    }
}
