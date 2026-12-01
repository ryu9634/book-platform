package com.ryu.ebook.admin.coupon.dto;

import com.ryu.ebook.coupon.domain.Coupon;
import com.ryu.ebook.coupon.domain.CouponStatus;
import com.ryu.ebook.coupon.domain.DiscountType;
import java.time.LocalDateTime;

public record AdminCouponResponse(Long couponId, String name, DiscountType discountType, long discountValue,
        long minOrderAmount, Long maxDiscountAmount, LocalDateTime validFrom, LocalDateTime validTo, Integer issueLimit,
        int issuedCount, CouponStatus status, boolean issuable) {

    public static AdminCouponResponse from(Coupon coupon, LocalDateTime now) {
        return new AdminCouponResponse(coupon.getId(), coupon.getName(), coupon.getDiscountType(),
                coupon.getDiscountValue(), coupon.getMinOrderAmount(), coupon.getMaxDiscountAmount(),
                coupon.getValidFrom(), coupon.getValidTo(), coupon.getIssueLimit(), coupon.getIssuedCount(),
                coupon.getStatus(), coupon.isIssuableAt(now));
    }

    public String discountLabel() {
        if (discountType == DiscountType.FIXED) {
            return "%,d원".formatted(discountValue);
        }
        return maxDiscountAmount == null ? "%d%%".formatted(discountValue)
                : "%d%% (최대 %,d원)".formatted(discountValue, maxDiscountAmount);
    }
}
