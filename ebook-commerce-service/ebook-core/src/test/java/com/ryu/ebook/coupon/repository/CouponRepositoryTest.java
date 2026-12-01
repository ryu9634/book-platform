package com.ryu.ebook.coupon.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ryu.ebook.coupon.CouponFixture;
import com.ryu.ebook.coupon.domain.Coupon;
import com.ryu.ebook.coupon.domain.MemberCoupon;
import com.ryu.ebook.coupon.domain.MemberCouponStatus;
import com.ryu.ebook.global.config.ClockConfig;
import com.ryu.ebook.global.config.JpaConfig;
import com.ryu.ebook.support.TestcontainersConfiguration;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({TestcontainersConfiguration.class, JpaConfig.class, ClockConfig.class})
class CouponRepositoryTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 15, 12, 0);
    private static final Long MEMBER_ID = 5L;

    @Autowired CouponRepository couponRepository;
    @Autowired MemberCouponRepository memberCouponRepository;

    private Coupon open;
    private Coupon soldOut;
    private Coupon stopped;
    private Coupon ended;

    // 발급 중 1개, 수량 소진 1개, 발급 중지 1개, 기간 종료 1개
    @BeforeEach
    void setUp() {
        open = CouponFixture.fixed("발급 중 쿠폰", 3000, 100);
        soldOut = CouponFixture.fixed("소진 쿠폰", 3000, 1);
        soldOut.issue(NOW);
        stopped = CouponFixture.fixed("중지 쿠폰", 3000, null);
        stopped.stop();
        ended = CouponFixture.builder("지난달 쿠폰").validFrom(NOW.minusMonths(2)).validTo(NOW.minusMonths(1)).build();
        couponRepository.saveAllAndFlush(java.util.List.of(open, soldOut, stopped, ended));
    }

    @Test
    @DisplayName("관리자 목록은 발급 중 여부와 이름으로 거르고, 조건이 없으면 전부 최근 등록순으로 돌려준다")
    void searchForAdmin_발급중여부_이름() {
        // when, then
        assertThat(couponRepository.searchForAdmin(null, null, NOW, PageRequest.of(0, 20)).getContent())
                .extracting(Coupon::getName).containsExactly("지난달 쿠폰", "중지 쿠폰", "소진 쿠폰", "발급 중 쿠폰");
        assertThat(couponRepository.searchForAdmin(true, null, NOW, PageRequest.of(0, 20)).getContent())
                .extracting(Coupon::getName).containsExactly("발급 중 쿠폰");
        assertThat(couponRepository.searchForAdmin(false, null, NOW, PageRequest.of(0, 20)).getContent())
                .extracting(Coupon::getName).containsExactly("지난달 쿠폰", "중지 쿠폰", "소진 쿠폰");
        assertThat(couponRepository.searchForAdmin(null, "중지", NOW, PageRequest.of(0, 20)).getContent())
                .extracting(Coupon::getName).containsExactly("중지 쿠폰");
        assertThat(couponRepository.searchForAdmin(null, null, NOW, PageRequest.of(0, 3)).getTotalElements())
                .isEqualTo(4);
    }

    @Test
    @DisplayName("받을 수 있는 쿠폰은 발급 중인 것 중 아직 받지 않은 것만이다")
    void findIssuableFor_발급중_미보유만() {
        // given: 발급 중 쿠폰이 하나 더 있고, 회원은 그중 하나를 이미 받았다
        Coupon another = couponRepository.save(CouponFixture.fixed("또 다른 쿠폰", 1000, null));
        memberCouponRepository.saveAndFlush(MemberCoupon.issue(open.getId(), MEMBER_ID));

        // when, then
        assertThat(couponRepository.findIssuableFor(MEMBER_ID, NOW)).extracting(Coupon::getId)
                .containsExactly(another.getId());
        assertThat(couponRepository.findIssuableFor(99L, NOW)).extracting(Coupon::getId)
                .containsExactly(open.getId(), another.getId());
    }

    @Test
    @DisplayName("내 쿠폰 목록은 쿠폰 정보를 조인해 최근에 받은 순으로 돌려준다")
    void findViewsByMemberId_쿠폰정보포함() {
        // given
        memberCouponRepository.save(MemberCoupon.issue(open.getId(), MEMBER_ID));
        MemberCoupon used = MemberCoupon.issue(stopped.getId(), MEMBER_ID);
        used.use(NOW);
        memberCouponRepository.saveAndFlush(used);
        memberCouponRepository.saveAndFlush(MemberCoupon.issue(open.getId(), 99L));

        // when
        var views = memberCouponRepository.findViewsByMemberId(MEMBER_ID);

        // then
        assertThat(views).extracting(MemberCouponView::name).containsExactly("중지 쿠폰", "발급 중 쿠폰");
        assertThat(views.get(0).status()).isEqualTo(MemberCouponStatus.USED);
        assertThat(views.get(1).usableAt(NOW)).isTrue();
        assertThat(views.get(1).usableAt(CouponFixture.VALID_TO)).isFalse();
    }

    @Test
    @DisplayName("같은 회원에게 같은 쿠폰을 두 번 저장하면 DB가 막는다")
    void save_같은쿠폰두번_유니크위반() {
        // given
        memberCouponRepository.saveAndFlush(MemberCoupon.issue(open.getId(), MEMBER_ID));

        // when, then
        assertThatThrownBy(() -> memberCouponRepository.saveAndFlush(MemberCoupon.issue(open.getId(), MEMBER_ID)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
