package com.ryu.ebook.coupon.repository;

import com.ryu.ebook.coupon.domain.DiscountType;
import com.ryu.ebook.coupon.domain.MemberCouponStatus;
import java.time.LocalDateTime;

// 내 쿠폰 목록용 조회 결과. 쿠폰 정의를 조인해 한 번에 가져옵니다.
public record MemberCouponView(Long memberCouponId, Long couponId, String name, DiscountType discountType,
        long discountValue, long minOrderAmount, Long maxDiscountAmount, LocalDateTime validFrom, LocalDateTime validTo,
        MemberCouponStatus status, LocalDateTime usedAt) {

    // 상태가 AVAILABLE이어도 사용 기간이 지났으면 쓸 수 없습니다.
    public boolean usableAt(LocalDateTime now) {
        return status == MemberCouponStatus.AVAILABLE && !now.isBefore(validFrom) && now.isBefore(validTo);
    }
}
