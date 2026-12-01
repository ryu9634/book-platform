package com.ryu.ebook.user.coupon.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.ryu.ebook.coupon.CouponFixture;
import com.ryu.ebook.coupon.domain.Coupon;
import com.ryu.ebook.coupon.domain.DiscountType;
import com.ryu.ebook.coupon.domain.MemberCoupon;
import com.ryu.ebook.coupon.domain.MemberCouponStatus;
import com.ryu.ebook.coupon.repository.CouponRepository;
import com.ryu.ebook.coupon.repository.MemberCouponRepository;
import com.ryu.ebook.coupon.repository.MemberCouponView;
import com.ryu.ebook.global.exception.ErrorCode;
import com.ryu.ebook.user.coupon.dto.MyCouponResponse;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CouponServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 15, 12, 0);
    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    private final CouponRepository couponRepository = mock(CouponRepository.class);
    private final MemberCouponRepository memberCouponRepository = mock(MemberCouponRepository.class);
    private final CouponService service = new CouponService(couponRepository, memberCouponRepository,
            Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE));

    @BeforeEach
    void setUp() {
        given(memberCouponRepository.save(any(MemberCoupon.class))).willAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    @DisplayName("발급하면 쿠폰을 잠그고 발급 수량을 올린 뒤 회원 쿠폰을 저장한다")
    void issue_정상_수량증가() {
        // given
        Coupon coupon = CouponFixture.fixed("선착순", 3000, 10);
        given(couponRepository.findByIdForUpdate(1L)).willReturn(Optional.of(coupon));

        // when
        service.issue(5L, 1L);

        // then
        assertThat(coupon.getIssuedCount()).isEqualTo(1);
        verify(memberCouponRepository).save(any(MemberCoupon.class));
    }

    @Test
    @DisplayName("이미 받은 쿠폰은 다시 받을 수 없고 발급 수량도 오르지 않는다")
    void issue_이미받음_예외() {
        // given
        Coupon coupon = CouponFixture.fixed("선착순", 3000, 10);
        given(couponRepository.findByIdForUpdate(1L)).willReturn(Optional.of(coupon));
        given(memberCouponRepository.existsByCouponIdAndMemberId(1L, 5L)).willReturn(true);

        // when, then
        assertThatThrownBy(() -> service.issue(5L, 1L)).extracting("errorCode").isEqualTo(ErrorCode.DUPLICATE_COUPON);
        assertThat(coupon.getIssuedCount()).isZero();
        verify(memberCouponRepository, never()).save(any());
    }

    @Test
    @DisplayName("수량이 소진된 쿠폰과 없는 쿠폰은 받을 수 없다")
    void issue_소진_없음_예외() {
        // given
        Coupon soldOut = CouponFixture.fixed("1장", 3000, 1);
        soldOut.issue(NOW);
        given(couponRepository.findByIdForUpdate(1L)).willReturn(Optional.of(soldOut));
        given(couponRepository.findByIdForUpdate(2L)).willReturn(Optional.empty());

        // when, then
        assertThatThrownBy(() -> service.issue(5L, 1L)).extracting("errorCode").isEqualTo(ErrorCode.COUPON_SOLD_OUT);
        assertThatThrownBy(() -> service.issue(5L, 2L)).extracting("errorCode").isEqualTo(ErrorCode.COUPON_NOT_FOUND);
        verify(memberCouponRepository, never()).save(any());
    }

    @Test
    @DisplayName("내 쿠폰은 쓰지 않았어도 기간이 지났으면 만료로, 기간 전이면 사용 기간 전으로 보여 준다")
    void myCoupons_화면상태() {
        // given
        given(memberCouponRepository.findViewsByMemberId(5L)).willReturn(List.of(
                view(1L, NOW.minusDays(1), NOW.plusDays(1), MemberCouponStatus.AVAILABLE),
                view(2L, NOW.minusDays(2), NOW, MemberCouponStatus.AVAILABLE),
                view(3L, NOW.plusDays(1), NOW.plusDays(2), MemberCouponStatus.AVAILABLE),
                view(4L, NOW.minusDays(1), NOW.plusDays(1), MemberCouponStatus.USED)));

        // when, then
        assertThat(service.myCoupons(5L)).extracting(MyCouponResponse::state).containsExactly(
                MyCouponResponse.State.USABLE, MyCouponResponse.State.EXPIRED, MyCouponResponse.State.NOT_STARTED,
                MyCouponResponse.State.USED);
    }

    private MemberCouponView view(Long id, LocalDateTime from, LocalDateTime to, MemberCouponStatus status) {
        return new MemberCouponView(id, id, "쿠폰 " + id, DiscountType.FIXED, 3000, 0, null, from, to, status,
                status == MemberCouponStatus.USED ? NOW : null);
    }
}
