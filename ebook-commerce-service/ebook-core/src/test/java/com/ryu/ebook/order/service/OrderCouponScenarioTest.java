package com.ryu.ebook.order.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ryu.ebook.coupon.domain.Coupon;
import com.ryu.ebook.coupon.domain.DiscountType;
import com.ryu.ebook.coupon.domain.MemberCoupon;
import com.ryu.ebook.coupon.domain.MemberCouponStatus;
import com.ryu.ebook.coupon.repository.CouponRepository;
import com.ryu.ebook.coupon.repository.MemberCouponRepository;
import com.ryu.ebook.ebook.EbookFixture;
import com.ryu.ebook.ebook.domain.Ebook;
import com.ryu.ebook.ebook.repository.EbookRepository;
import com.ryu.ebook.global.exception.BusinessException;
import com.ryu.ebook.global.exception.ErrorCode;
import com.ryu.ebook.member.MemberFixture;
import com.ryu.ebook.member.domain.Member;
import com.ryu.ebook.member.repository.MemberRepository;
import com.ryu.ebook.order.domain.OrderStatus;
import com.ryu.ebook.order.domain.Orders;
import com.ryu.ebook.order.repository.OrdersRepository;
import com.ryu.ebook.order.repository.SalesRepository;
import com.ryu.ebook.payment.domain.PaymentMethod;
import com.ryu.ebook.payment.repository.PaymentRepository;
import com.ryu.ebook.payment.service.PaymentService;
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
import org.springframework.jdbc.core.JdbcTemplate;

// 쿠폰을 쓴 주문을 실제 Oracle에서 확인합니다: 할인 결제, 항목 환불 금액, 취소 시 쿠폰 복구, 같은 쿠폰 동시 사용.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class OrderCouponScenarioTest {

    @Autowired OrderService orderService;
    @Autowired PaymentService paymentService;
    @Autowired RefundService refundService;
    @Autowired RefundTransactionService refundTransactionService;
    @Autowired OrdersRepository ordersRepository;
    @Autowired PaymentRepository paymentRepository;
    @Autowired SalesRepository salesRepository;
    @Autowired EbookRepository ebookRepository;
    @Autowired MemberRepository memberRepository;
    @Autowired CouponRepository couponRepository;
    @Autowired MemberCouponRepository memberCouponRepository;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired Clock clock;

    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("DELETE FROM BOOKSHELF");
        jdbcTemplate.update("DELETE FROM PAYMENT");
        jdbcTemplate.update("DELETE FROM ORDER_ITEM");
        jdbcTemplate.update("DELETE FROM ORDERS");
        jdbcTemplate.update("DELETE FROM MEMBER_COUPON");
        jdbcTemplate.update("DELETE FROM COUPON");
        jdbcTemplate.update("DELETE FROM EBOOK");
        jdbcTemplate.update("DELETE FROM MEMBER");
    }

    @Test
    @DisplayName("쿠폰을 쓰면 할인한 금액으로 결제하고, 항목을 환불하면 그 항목의 실제 결제액만 돌려주며 매출에도 그 금액이 잡힌다")
    void 쿠폰주문_결제_항목환불() {
        // given: 9,000원 + 18,000원 주문에 10% 쿠폰(2,700원 할인 → A 900원, B 1,800원)
        Ebook a = ebookRepository.save(EbookFixture.ebook("9780000000401", "A", 10000, 9000));
        Ebook b = ebookRepository.save(EbookFixture.ebook("9780000000402", "B", 20000, 18000));
        Member member = memberRepository.save(MemberFixture.activeMember("coupon01", "coupon01@example.com"));
        MemberCoupon memberCoupon = issue(member, rateCoupon(10, null, 0));

        // when: 주문과 결제
        assertThat(orderService.usableCoupons(member.getId(), 27000))
                .containsExactly(new OrderService.UsableCoupon(memberCoupon.getId(), "10% 쿠폰", 2700));
        String orderNo = orderService.create(member.getId(), List.of(a.getId(), b.getId()), PaymentMethod.MOCK,
                memberCoupon.getId());

        // then
        Orders order = ordersRepository.findByOrderNo(orderNo).orElseThrow();
        assertThat(order.getDiscountAmount()).isEqualTo(2700);
        assertThat(order.getPaidAmount()).isEqualTo(24300);
        assertThat(paymentRepository.findByOrderId(order.getId()).orElseThrow().getAmount()).isEqualTo(24300);
        assertThat(memberCouponRepository.findById(memberCoupon.getId()).orElseThrow().getStatus())
                .isEqualTo(MemberCouponStatus.USED);
        assertThat(orderService.usableCoupons(member.getId(), 27000)).isEmpty();
        assertThat(paymentService.approve(member.getId(), orderNo, false).approved()).isTrue();

        // 항목 A 환불: PG에 취소 요청할 금액은 9,000원이 아니라 실제 결제액 8,100원
        Long itemA = jdbcTemplate.queryForObject(
                "SELECT ORDER_ITEM_ID FROM ORDER_ITEM WHERE ORDER_ID = ? AND EBOOK_ID = ?", Long.class, order.getId(), a.getId());
        assertThat(refundTransactionService.prepareMemberRefund(member.getId(), orderNo, itemA).amount()).isEqualTo(8100);
        refundService.refundByMember(member.getId(), orderNo, itemA);

        // 매출은 남은 항목 B의 실제 결제액 16,200원. 결제한 주문의 쿠폰은 환불해도 되돌리지 않는다
        LocalDateTime now = LocalDateTime.now(clock);
        assertThat(salesRepository.total(now.minusDays(1), now.plusDays(1)).amount()).isEqualTo(16200);
        assertThat(memberCouponRepository.findById(memberCoupon.getId()).orElseThrow().getStatus())
                .isEqualTo(MemberCouponStatus.USED);
    }

    @Test
    @DisplayName("결제 전에 주문을 취소하면 쿠폰을 다시 쓸 수 있다")
    void 결제전취소_쿠폰복구() {
        // given
        Ebook a = ebookRepository.save(EbookFixture.ebook("9780000000403", "A", 10000, 9000));
        Member member = memberRepository.save(MemberFixture.activeMember("coupon02", "coupon02@example.com"));
        MemberCoupon memberCoupon = issue(member, fixedCoupon(3000, 0));
        String orderNo = orderService.create(member.getId(), List.of(a.getId()), PaymentMethod.MOCK, memberCoupon.getId());

        // when
        orderService.cancel(member.getId(), orderNo);

        // then
        assertThat(ordersRepository.findByOrderNo(orderNo).orElseThrow().getStatus()).isEqualTo(OrderStatus.CANCELED);
        assertThat(memberCouponRepository.findById(memberCoupon.getId()).orElseThrow().isAvailable()).isTrue();
        String retried = orderService.create(member.getId(), List.of(a.getId()), PaymentMethod.MOCK, memberCoupon.getId());
        assertThat(ordersRepository.findByOrderNo(retried).orElseThrow().getPaidAmount()).isEqualTo(6000);
    }

    @Test
    @DisplayName("남의 쿠폰, 최소 주문 금액에 못 미치는 쿠폰으로는 주문할 수 없고 주문도 만들어지지 않는다")
    void 쓸수없는쿠폰_주문안됨() {
        // given
        Ebook a = ebookRepository.save(EbookFixture.ebook("9780000000404", "A", 10000, 9000));
        Member member = memberRepository.save(MemberFixture.activeMember("coupon03", "coupon03@example.com"));
        Member other = memberRepository.save(MemberFixture.activeMember("coupon04", "coupon04@example.com"));
        MemberCoupon others = issue(other, fixedCoupon(3000, 0));
        MemberCoupon minOrder = issue(member, fixedCoupon(3000, 10000));

        // when, then
        assertThatThrownBy(() -> orderService.create(member.getId(), List.of(a.getId()), PaymentMethod.MOCK, others.getId()))
                .extracting("errorCode").isEqualTo(ErrorCode.COUPON_NOT_FOUND);
        assertThatThrownBy(() -> orderService.create(member.getId(), List.of(a.getId()), PaymentMethod.MOCK, minOrder.getId()))
                .extracting("errorCode").isEqualTo(ErrorCode.COUPON_NOT_USABLE);
        assertThat(ordersRepository.count()).isZero();
        assertThat(memberCouponRepository.findById(minOrder.getId()).orElseThrow().isAvailable()).isTrue();
    }

    @Test
    @DisplayName("같은 쿠폰으로 주문 두 건이 동시에 들어와도 한 건만 쿠폰을 쓴다")
    void 같은쿠폰_동시주문_한건만() throws InterruptedException {
        // given
        Ebook a = ebookRepository.save(EbookFixture.ebook("9780000000405", "A", 10000, 9000));
        Ebook b = ebookRepository.save(EbookFixture.ebook("9780000000406", "B", 20000, 18000));
        Member member = memberRepository.save(MemberFixture.activeMember("coupon05", "coupon05@example.com"));
        MemberCoupon memberCoupon = issue(member, fixedCoupon(3000, 0));
        List<Long> ebookIds = List.of(a.getId(), b.getId());

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        List<ErrorCode> failures = Collections.synchronizedList(new ArrayList<>());

        // when: 서로 다른 전자책으로 같은 쿠폰을 쓴다
        for (Long ebookId : ebookIds) {
            executor.submit(() -> {
                start.await();
                try {
                    orderService.create(member.getId(), List.of(ebookId), PaymentMethod.MOCK, memberCoupon.getId());
                } catch (BusinessException e) {
                    failures.add(e.getErrorCode());
                }
                return null;
            });
        }
        start.countDown();
        executor.shutdown();
        assertThat(executor.awaitTermination(30, TimeUnit.SECONDS)).isTrue();

        // then
        assertThat(failures).containsExactly(ErrorCode.COUPON_NOT_USABLE);
        assertThat(ordersRepository.count()).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ORDERS WHERE MEMBER_COUPON_ID = ?", Long.class,
                memberCoupon.getId())).isEqualTo(1);
    }

    private MemberCoupon issue(Member member, Coupon coupon) {
        Coupon saved = couponRepository.save(coupon);
        return memberCouponRepository.save(MemberCoupon.issue(saved.getId(), member.getId()));
    }

    private Coupon fixedCoupon(long amount, long minOrderAmount) {
        return builder("%,d원 쿠폰".formatted(amount)).discountType(DiscountType.FIXED).discountValue(amount)
                .minOrderAmount(minOrderAmount).build();
    }

    private Coupon rateCoupon(long percent, Long maxDiscountAmount, long minOrderAmount) {
        return builder(percent + "% 쿠폰").discountType(DiscountType.RATE).discountValue(percent)
                .maxDiscountAmount(maxDiscountAmount).minOrderAmount(minOrderAmount).build();
    }

    // 실제 시계 기준으로 지금 쓸 수 있는 쿠폰
    private Coupon.CouponBuilder builder(String name) {
        LocalDateTime now = LocalDateTime.now(clock);
        return Coupon.builder().name(name).validFrom(now.minusDays(1)).validTo(now.plusDays(1));
    }
}
