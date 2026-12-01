package com.ryu.ebook.coupon.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ryu.ebook.global.exception.ErrorCode;
import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class MemberCouponTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 15, 12, 0);

    @Test
    @DisplayName("쿠폰은 한 번만 쓸 수 있다")
    void use_두번_예외() {
        // given
        MemberCoupon memberCoupon = MemberCoupon.issue(1L, 5L);

        // when
        memberCoupon.use(NOW);

        // then
        assertThat(memberCoupon.getStatus()).isEqualTo(MemberCouponStatus.USED);
        assertThat(memberCoupon.getUsedAt()).isEqualTo(NOW);
        assertThatThrownBy(() -> memberCoupon.use(NOW)).extracting("errorCode").isEqualTo(ErrorCode.COUPON_NOT_USABLE);
    }

    @Test
    @DisplayName("사용한 쿠폰을 되돌리면 다시 쓸 수 있다")
    void restore_사용한쿠폰_다시사용가능() {
        // given
        MemberCoupon memberCoupon = MemberCoupon.issue(1L, 5L);
        memberCoupon.use(NOW);

        // when
        memberCoupon.restore();

        // then
        assertThat(memberCoupon.isAvailable()).isTrue();
        assertThat(memberCoupon.getUsedAt()).isNull();
    }
}
