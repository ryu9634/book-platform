package com.ryu.ebook.coupon;

import com.ryu.ebook.coupon.domain.Coupon;
import com.ryu.ebook.coupon.domain.DiscountType;
import java.time.LocalDateTime;

public final class CouponFixture {

    // 2026년 11월 한 달 동안 유효한 쿠폰을 만듭니다.
    public static final LocalDateTime VALID_FROM = LocalDateTime.of(2026, 11, 1, 0, 0);
    public static final LocalDateTime VALID_TO = LocalDateTime.of(2026, 12, 1, 0, 0);

    private CouponFixture() {
    }

    public static Coupon fixed(String name, long amount, Integer issueLimit) {
        return builder(name).discountType(DiscountType.FIXED).discountValue(amount).issueLimit(issueLimit).build();
    }

    public static Coupon rate(String name, long percent, Long maxDiscountAmount) {
        return builder(name).discountType(DiscountType.RATE).discountValue(percent).maxDiscountAmount(maxDiscountAmount)
                .build();
    }

    public static Coupon.CouponBuilder builder(String name) {
        return Coupon.builder().name(name).discountType(DiscountType.FIXED).discountValue(3000).minOrderAmount(0)
                .validFrom(VALID_FROM).validTo(VALID_TO);
    }
}
