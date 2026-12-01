package com.ryu.ebook.coupon.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ryu.ebook.coupon.CouponFixture;
import com.ryu.ebook.global.exception.ErrorCode;
import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CouponTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 15, 12, 0);

    @ParameterizedTest
    @CsvSource({"10000, 3000", "3000, 3000", "2000, 2000"})
    @DisplayName("정액 쿠폰은 정해진 금액을 깎되 주문 금액보다 많이 깎지 않는다")
    void discountFor_정액(long orderAmount, long expected) {
        // given
        Coupon coupon = CouponFixture.fixed("3천원", 3000, null);

        // when, then
        assertThat(coupon.discountFor(orderAmount)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"10000, 1000", "9999, 999", "50000, 5000", "80000, 5000"})
    @DisplayName("정률 쿠폰은 원 미만을 버리고 최대 할인 금액까지만 깎는다")
    void discountFor_정률_상한(long orderAmount, long expected) {
        // given
        Coupon coupon = CouponFixture.rate("10%", 10, 5000L);

        // when, then
        assertThat(coupon.discountFor(orderAmount)).isEqualTo(expected);
    }

    @Test
    @DisplayName("최소 주문 금액에 못 미치면 할인하지 않고, 딱 맞으면 할인한다")
    void discountFor_최소주문금액_경계() {
        // given
        Coupon coupon = CouponFixture.builder("만원 이상").minOrderAmount(10000).build();

        // when, then
        assertThat(coupon.discountFor(9999)).isZero();
        assertThat(coupon.discountFor(10000)).isEqualTo(3000);
    }

    @Test
    @DisplayName("발급하면 발급 수량이 오르고, 수량을 다 쓰면 더 발급할 수 없다")
    void issue_수량소진_예외() {
        // given
        Coupon coupon = CouponFixture.fixed("선착순 2장", 3000, 2);

        // when
        coupon.issue(NOW);
        coupon.issue(NOW);

        // then
        assertThat(coupon.getIssuedCount()).isEqualTo(2);
        assertThat(coupon.isSoldOut()).isTrue();
        assertThatThrownBy(() -> coupon.issue(NOW)).extracting("errorCode").isEqualTo(ErrorCode.COUPON_SOLD_OUT);
        assertThat(coupon.getIssuedCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("기간 전, 종료 시각 이후, 발급 중지된 쿠폰은 발급할 수 없다")
    void issue_기간밖_중지_예외() {
        // given
        Coupon coupon = CouponFixture.fixed("11월 쿠폰", 3000, null);
        Coupon stopped = CouponFixture.fixed("중지", 3000, null);
        stopped.stop();

        // when, then: 종료 시각은 포함하지 않는다
        assertThatThrownBy(() -> coupon.issue(CouponFixture.VALID_FROM.minusSeconds(1)))
                .extracting("errorCode").isEqualTo(ErrorCode.COUPON_NOT_ISSUABLE);
        assertThatThrownBy(() -> coupon.issue(CouponFixture.VALID_TO))
                .extracting("errorCode").isEqualTo(ErrorCode.COUPON_NOT_ISSUABLE);
        assertThatThrownBy(() -> stopped.issue(NOW)).extracting("errorCode").isEqualTo(ErrorCode.COUPON_NOT_ISSUABLE);
        coupon.issue(CouponFixture.VALID_FROM);
        assertThat(coupon.getIssuedCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("발급을 중지해도 이미 받은 쿠폰은 기간 안에 쓸 수 있다")
    void isUsableAt_중지된쿠폰_사용가능() {
        // given
        Coupon coupon = CouponFixture.fixed("중지", 3000, null);
        coupon.stop();

        // when, then
        assertThat(coupon.isIssuableAt(NOW)).isFalse();
        assertThat(coupon.isUsableAt(NOW)).isTrue();
        assertThat(coupon.isUsableAt(CouponFixture.VALID_TO)).isFalse();
    }

    @Test
    @DisplayName("정률 100% 초과, 0 이하 할인 값, 뒤바뀐 기간, 0장 이하 수량으로는 쿠폰을 만들 수 없다")
    void create_잘못된값_예외() {
        // when, then
        assertThatThrownBy(() -> CouponFixture.rate("101%", 101, null))
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_COUPON);
        assertThatThrownBy(() -> CouponFixture.fixed("0원", 0, null))
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_COUPON);
        assertThatThrownBy(() -> CouponFixture.builder("기간").validFrom(CouponFixture.VALID_TO)
                .validTo(CouponFixture.VALID_FROM).build()).extracting("errorCode").isEqualTo(ErrorCode.INVALID_COUPON);
        assertThatThrownBy(() -> CouponFixture.fixed("0장", 3000, 0))
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_COUPON);
    }

    @Test
    @DisplayName("정액 쿠폰에 넣은 최대 할인 금액은 저장하지 않는다")
    void create_정액_상한무시() {
        // when
        Coupon coupon = CouponFixture.builder("정액").maxDiscountAmount(1000L).build();

        // then
        assertThat(coupon.getMaxDiscountAmount()).isNull();
        assertThat(coupon.discountFor(10000)).isEqualTo(3000);
    }
}
