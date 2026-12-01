package com.ryu.ebook.user.coupon.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ryu.ebook.coupon.domain.Coupon;
import com.ryu.ebook.coupon.domain.DiscountType;
import com.ryu.ebook.coupon.repository.CouponRepository;
import com.ryu.ebook.coupon.repository.MemberCouponRepository;
import com.ryu.ebook.global.exception.BusinessException;
import com.ryu.ebook.global.exception.ErrorCode;
import com.ryu.ebook.support.RedisTestcontainersConfiguration;
import com.ryu.ebook.support.TestcontainersConfiguration;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

// 선착순 쿠폰 발급을 실제 Oracle에서 동시에 요청해, 비관적 락과 UNIQUE 제약이 수량과 중복을 지키는지 확인합니다.
@Import({TestcontainersConfiguration.class, RedisTestcontainersConfiguration.class})
@ActiveProfiles("test")
@SpringBootTest
class CouponIssueConcurrencyTest {

    @Autowired CouponService couponService;
    @Autowired CouponRepository couponRepository;
    @Autowired MemberCouponRepository memberCouponRepository;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired Clock clock;

    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("DELETE FROM MEMBER_COUPON");
        jdbcTemplate.update("DELETE FROM COUPON");
    }

    @Test
    @DisplayName("10장짜리 쿠폰에 회원 30명이 동시에 요청해도 정확히 10장만 발급되고 나머지는 소진 오류를 받는다")
    void issue_동시요청_수량초과없음() throws InterruptedException {
        // given
        Long couponId = couponRepository.save(coupon(10)).getId();
        int members = 30;

        // when: 회원 ID 1001~1030이 한꺼번에 요청한다
        List<ErrorCode> failures = runConcurrently(members, index -> couponService.issue(1001L + index, couponId));

        // then
        assertThat(memberCouponRepository.countByCouponId(couponId)).isEqualTo(10);
        assertThat(couponRepository.findById(couponId).orElseThrow().getIssuedCount()).isEqualTo(10);
        assertThat(failures).hasSize(20).containsOnly(ErrorCode.COUPON_SOLD_OUT);
    }

    @Test
    @DisplayName("같은 회원이 같은 쿠폰을 동시에 여러 번 요청해도 한 장만 발급되고 발급 수량도 1만 오른다")
    void issue_같은회원동시요청_한장만() throws InterruptedException {
        // given
        Long couponId = couponRepository.save(coupon(10)).getId();

        // when
        List<ErrorCode> failures = runConcurrently(5, index -> couponService.issue(2001L, couponId));

        // then
        assertThat(memberCouponRepository.countByCouponId(couponId)).isEqualTo(1);
        assertThat(couponRepository.findById(couponId).orElseThrow().getIssuedCount()).isEqualTo(1);
        assertThat(failures).hasSize(4).containsOnly(ErrorCode.DUPLICATE_COUPON);
    }

    private Coupon coupon(int issueLimit) {
        LocalDateTime now = LocalDateTime.now(clock);
        return Coupon.builder().name("선착순 쿠폰").discountType(DiscountType.FIXED).discountValue(3000)
                .minOrderAmount(0).validFrom(now.minusDays(1)).validTo(now.plusDays(1)).issueLimit(issueLimit).build();
    }

    // 모든 스레드를 같은 순간에 출발시키고, 실패한 요청의 에러 코드를 모읍니다.
    private List<ErrorCode> runConcurrently(int threads, IssueCall call) throws InterruptedException {
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<ErrorCode> failures = Collections.synchronizedList(new ArrayList<>());
        for (int i = 0; i < threads; i++) {
            int index = i;
            executor.submit(() -> {
                start.await();
                try {
                    call.issue(index);
                } catch (BusinessException e) {
                    failures.add(e.getErrorCode());
                } catch (DataIntegrityViolationException e) {
                    // 조회로 거르지 못한 중복은 UNIQUE 제약이 막습니다. 화면과 API는 이를 "이미 받은 쿠폰"으로 안내합니다.
                    failures.add(ErrorCode.DUPLICATE_COUPON);
                }
                return null;
            });
        }
        start.countDown();
        executor.shutdown();
        assertThat(executor.awaitTermination(60, TimeUnit.SECONDS)).isTrue();
        return failures;
    }

    @FunctionalInterface
    private interface IssueCall {
        void issue(int index);
    }
}
