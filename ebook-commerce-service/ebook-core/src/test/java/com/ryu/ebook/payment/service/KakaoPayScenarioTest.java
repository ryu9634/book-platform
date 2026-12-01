package com.ryu.ebook.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.ryu.ebook.bookshelf.repository.BookshelfRepository;
import com.ryu.ebook.coupon.domain.Coupon;
import com.ryu.ebook.coupon.domain.DiscountType;
import com.ryu.ebook.coupon.domain.MemberCoupon;
import com.ryu.ebook.coupon.repository.CouponRepository;
import com.ryu.ebook.coupon.repository.MemberCouponRepository;
import com.ryu.ebook.ebook.EbookFixture;
import com.ryu.ebook.ebook.domain.Ebook;
import com.ryu.ebook.ebook.repository.EbookRepository;
import com.ryu.ebook.global.exception.ErrorCode;
import com.ryu.ebook.member.MemberFixture;
import com.ryu.ebook.member.domain.Member;
import com.ryu.ebook.member.repository.MemberRepository;
import com.ryu.ebook.order.domain.OrderStatus;
import com.ryu.ebook.order.domain.Orders;
import com.ryu.ebook.order.repository.OrdersRepository;
import com.ryu.ebook.order.service.OrderService;
import com.ryu.ebook.order.service.RefundService;
import com.ryu.ebook.payment.domain.Payment;
import com.ryu.ebook.payment.domain.PaymentMethod;
import com.ryu.ebook.payment.domain.PaymentStatus;
import com.ryu.ebook.payment.gateway.PaymentGateway.PgResult;
import com.ryu.ebook.payment.kakaopay.KakaoPayClient;
import com.ryu.ebook.payment.repository.PaymentRepository;
import com.ryu.ebook.support.TestcontainersConfiguration;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

// 카카오페이 결제 흐름을 실제 Oracle에서 확인합니다. 카카오페이 서버만 대역으로 바꿉니다.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class KakaoPayScenarioTest {

    @Autowired OrderService orderService;
    @Autowired KakaoPayService kakaoPayService;
    @Autowired PaymentService paymentService;
    @Autowired RefundService refundService;
    @Autowired OrdersRepository ordersRepository;
    @Autowired PaymentRepository paymentRepository;
    @Autowired BookshelfRepository bookshelfRepository;
    @Autowired EbookRepository ebookRepository;
    @Autowired MemberRepository memberRepository;
    @Autowired CouponRepository couponRepository;
    @Autowired MemberCouponRepository memberCouponRepository;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired Clock clock;

    @MockitoBean KakaoPayClient kakaoPayClient;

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
    @DisplayName("준비 → 승인으로 결제가 완료되어 서재가 생기고, 항목을 환불하면 카카오페이에 그 항목 금액만 부분 취소를 요청한다")
    void 준비_승인_부분환불() {
        // given: 9,000원 + 18,000원 주문
        Ebook a = ebookRepository.save(EbookFixture.ebook("9780000000801", "A", 10000, 9000));
        Ebook b = ebookRepository.save(EbookFixture.ebook("9780000000802", "B", 20000, 18000));
        Member member = memberRepository.save(MemberFixture.activeMember("kakao01", "kakao01@example.com"));
        String orderNo = orderService.create(member.getId(), List.of(a.getId(), b.getId()), PaymentMethod.KAKAOPAY);
        given(kakaoPayClient.ready(orderNo, member.getId(), "A 외 1건", 2, 27000))
                .willReturn(new KakaoPayClient.ReadyResult("T-100", "https://pay.test/redirect"));
        given(kakaoPayClient.approve("T-100", orderNo, member.getId(), "pg-token")).willReturn(PgResult.ok("T-100"));
        given(kakaoPayClient.cancel(eq("T-100"), anyLong())).willReturn(PgResult.ok("T-100"));

        // when: 준비
        KakaoPayService.ReadyOutcome ready = kakaoPayService.ready(member.getId(), orderNo);

        // then: 결제 고유번호가 저장되고 주문은 아직 결제 대기
        assertThat(ready.redirectUrl()).isEqualTo("https://pay.test/redirect");
        Orders order = ordersRepository.findByOrderNo(orderNo).orElseThrow();
        assertThat(payment(order).getPgTid()).isEqualTo("T-100");
        assertThat(payment(order).getStatus()).isEqualTo(PaymentStatus.READY);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);

        // when: 승인
        assertThat(kakaoPayService.approve(member.getId(), orderNo, "pg-token").approved()).isTrue();

        // then
        assertThat(ordersRepository.findByOrderNo(orderNo).orElseThrow().getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(payment(order).getStatus()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(bookshelfRepository.findByMemberIdAndEbookIdInAndActiveTrue(member.getId(), List.of(a.getId(), b.getId())))
                .hasSize(2);

        // when: A 항목 환불
        Long itemA = jdbcTemplate.queryForObject(
                "SELECT ORDER_ITEM_ID FROM ORDER_ITEM WHERE ORDER_ID = ? AND EBOOK_ID = ?", Long.class, order.getId(), a.getId());
        refundService.refundByMember(member.getId(), orderNo, itemA);

        // then: 카카오페이에는 9,000원만 취소를 요청하고, 주문은 남은 항목이 있어 결제 완료 상태다
        verify(kakaoPayClient).cancel("T-100", 9000);
        assertThat(ordersRepository.findByOrderNo(orderNo).orElseThrow().getStatus()).isEqualTo(OrderStatus.PAID);
    }

    @Test
    @DisplayName("카카오페이가 승인을 거절하면 결제 실패로 기록되고 주문은 결제 대기로 남아 다시 결제할 수 있다")
    void 승인거절_재결제가능() {
        // given
        Ebook a = ebookRepository.save(EbookFixture.ebook("9780000000803", "A", 10000, 9000));
        Member member = memberRepository.save(MemberFixture.activeMember("kakao02", "kakao02@example.com"));
        String orderNo = orderService.create(member.getId(), List.of(a.getId()), PaymentMethod.KAKAOPAY);
        given(kakaoPayClient.ready(any(), any(), any(), anyInt(), anyLong()))
                .willReturn(new KakaoPayClient.ReadyResult("T-200", "https://pay.test/1"))
                .willReturn(new KakaoPayClient.ReadyResult("T-201", "https://pay.test/2"));
        given(kakaoPayClient.approve("T-200", orderNo, member.getId(), "token-1")).willReturn(PgResult.fail("결제 한도를 초과했습니다."));
        given(kakaoPayClient.approve("T-201", orderNo, member.getId(), "token-2")).willReturn(PgResult.ok("T-201"));
        kakaoPayService.ready(member.getId(), orderNo);

        // when: 첫 승인은 거절
        PaymentService.PaymentOutcome rejected = kakaoPayService.approve(member.getId(), orderNo, "token-1");

        // then
        assertThat(rejected.approved()).isFalse();
        Orders order = ordersRepository.findByOrderNo(orderNo).orElseThrow();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(payment(order).getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(payment(order).getFailReason()).isEqualTo("결제 한도를 초과했습니다.");

        // when: 다시 준비하고 승인
        kakaoPayService.ready(member.getId(), orderNo);
        assertThat(kakaoPayService.approve(member.getId(), orderNo, "token-2").approved()).isTrue();

        // then: 새 결제 고유번호로 승인된다
        assertThat(payment(order).getPgTid()).isEqualTo("T-201");
        assertThat(ordersRepository.findByOrderNo(orderNo).orElseThrow().getStatus()).isEqualTo(OrderStatus.PAID);
    }

    @Test
    @DisplayName("카카오페이로 만든 주문은 테스트 결제로 승인할 수 없다")
    void 카카오페이주문_테스트결제불가() {
        // given
        Ebook a = ebookRepository.save(EbookFixture.ebook("9780000000804", "A", 10000, 9000));
        Member member = memberRepository.save(MemberFixture.activeMember("kakao03", "kakao03@example.com"));
        String orderNo = orderService.create(member.getId(), List.of(a.getId()), PaymentMethod.KAKAOPAY);

        // when, then
        assertThatThrownBy(() -> paymentService.approve(member.getId(), orderNo, false))
                .extracting("errorCode").isEqualTo(ErrorCode.PAYMENT_FAILED);
        assertThat(ordersRepository.findByOrderNo(orderNo).orElseThrow().getStatus()).isEqualTo(OrderStatus.PENDING);
    }

    @Test
    @DisplayName("쿠폰으로 전액 할인된 카카오페이 주문은 카카오페이를 거치지 않고 결제 완료되고, 환불할 때도 카카오페이를 부르지 않는다")
    void 전액할인_PG없이완료() {
        // given: 9,000원 책에 9,000원 쿠폰
        Ebook a = ebookRepository.save(EbookFixture.ebook("9780000000805", "A", 10000, 9000));
        Member member = memberRepository.save(MemberFixture.activeMember("kakao04", "kakao04@example.com"));
        LocalDateTime now = LocalDateTime.now(clock);
        Coupon coupon = couponRepository.save(Coupon.builder().name("9천원 쿠폰").discountType(DiscountType.FIXED)
                .discountValue(9000).minOrderAmount(0).validFrom(now.minusDays(1)).validTo(now.plusDays(1)).build());
        MemberCoupon memberCoupon = memberCouponRepository.save(MemberCoupon.issue(coupon.getId(), member.getId()));
        String orderNo = orderService.create(member.getId(), List.of(a.getId()), PaymentMethod.KAKAOPAY, memberCoupon.getId());

        // when
        KakaoPayService.ReadyOutcome ready = kakaoPayService.ready(member.getId(), orderNo);

        // then
        assertThat(ready.alreadyPaid()).isTrue();
        Orders order = ordersRepository.findByOrderNo(orderNo).orElseThrow();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(order.getPaidAmount()).isZero();
        verify(kakaoPayClient, never()).ready(any(), any(), any(), anyInt(), anyLong());

        // when: 환불
        Long item = jdbcTemplate.queryForObject("SELECT ORDER_ITEM_ID FROM ORDER_ITEM WHERE ORDER_ID = ?", Long.class, order.getId());
        refundService.refundByMember(member.getId(), orderNo, item);

        // then
        verify(kakaoPayClient, never()).cancel(any(), anyLong());
        assertThat(ordersRepository.findByOrderNo(orderNo).orElseThrow().getStatus()).isEqualTo(OrderStatus.REFUNDED);
    }

    private Payment payment(Orders order) {
        return paymentRepository.findByOrderId(order.getId()).orElseThrow();
    }
}
