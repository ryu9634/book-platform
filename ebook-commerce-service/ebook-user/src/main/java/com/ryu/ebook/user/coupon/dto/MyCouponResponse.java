package com.ryu.ebook.user.coupon.dto;

import com.ryu.ebook.coupon.domain.DiscountType;
import com.ryu.ebook.coupon.repository.MemberCouponView;
import java.time.LocalDateTime;

// 내 쿠폰. state는 화면에 보여 줄 상태로, 아직 쓰지 않았어도 기간이 지났으면 EXPIRED입니다.
public record MyCouponResponse(Long memberCouponId, String name, DiscountType discountType, long discountValue,
        long minOrderAmount, Long maxDiscountAmount, LocalDateTime validTo, State state, LocalDateTime usedAt) {

    public enum State {
        USABLE, NOT_STARTED, USED, EXPIRED
    }

    public static MyCouponResponse from(MemberCouponView view, LocalDateTime now) {
        return new MyCouponResponse(view.memberCouponId(), view.name(), view.discountType(), view.discountValue(),
                view.minOrderAmount(), view.maxDiscountAmount(), view.validTo(), stateOf(view, now), view.usedAt());
    }

    public String discountLabel() {
        return CouponLabels.discount(discountType, discountValue, maxDiscountAmount);
    }

    private static State stateOf(MemberCouponView view, LocalDateTime now) {
        return switch (view.status()) {
            case USED -> State.USED;
            case EXPIRED -> State.EXPIRED;
            case AVAILABLE -> {
                if (view.usableAt(now)) {
                    yield State.USABLE;
                }
                yield now.isBefore(view.validFrom()) ? State.NOT_STARTED : State.EXPIRED;
            }
        };
    }
}
