package com.ryu.ebook.user.coupon.dto;

import com.ryu.ebook.coupon.domain.DiscountType;

// 화면에 보여 줄 할인 문구. "3,000원 할인", "10% 할인 (최대 5,000원)"
final class CouponLabels {

    private CouponLabels() {
    }

    static String discount(DiscountType type, long value, Long maxDiscountAmount) {
        if (type == DiscountType.FIXED) {
            return "%,d원 할인".formatted(value);
        }
        return maxDiscountAmount == null ? "%d%% 할인".formatted(value)
                : "%d%% 할인 (최대 %,d원)".formatted(value, maxDiscountAmount);
    }
}
