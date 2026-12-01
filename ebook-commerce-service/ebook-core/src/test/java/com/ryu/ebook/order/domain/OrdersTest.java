package com.ryu.ebook.order.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ryu.ebook.global.exception.ErrorCode;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class OrdersTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 4, 12, 0);

    private Orders order() {
        Orders order = Orders.create("20261104-000001", 1L, NOW,
                List.of(new Orders.Line(10L, "A", 9000), new Orders.Line(11L, "B", 12000)));
        ReflectionTestUtils.setField(order.getItems().get(0), "id", 100L);
        ReflectionTestUtils.setField(order.getItems().get(1), "id", 101L);
        return order;
    }

    @Test
    @DisplayName("주문 금액은 항목 판매가 스냅샷의 합이고, 빈 주문은 만들 수 없다")
    void create_합계_빈주문() {
        assertThat(order().getPaidAmount()).isEqualTo(21000);
        assertThatThrownBy(() -> Orders.create("x", 1L, NOW, List.of()))
                .extracting("errorCode").isEqualTo(ErrorCode.EMPTY_ORDER);
    }

    @Test
    @DisplayName("결제 대기 주문만 결제·취소할 수 있다")
    void pay_cancel_결제대기만() {
        Orders order = order();
        order.pay(NOW);
        assertThatThrownBy(() -> order.cancel(NOW)).extracting("errorCode").isEqualTo(ErrorCode.ORDER_NOT_PENDING);
        assertThatThrownBy(() -> order.pay(NOW)).extracting("errorCode").isEqualTo(ErrorCode.ORDER_NOT_PENDING);
    }

    @Test
    @DisplayName("항목을 하나씩 환불하고, 모든 항목이 환불되면 주문이 환불 상태가 된다")
    void refundItem_부분_전체() {
        Orders order = order();
        order.pay(NOW);

        order.refundItem(100L);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
        order.refundItem(101L);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.REFUNDED);
        assertThatThrownBy(() -> order.refundItem(101L)).extracting("errorCode").isEqualTo(ErrorCode.REFUND_NOT_ALLOWED);
    }

    @Test
    @DisplayName("쿠폰 할인은 항목 가격에 비례해 나누고, 항목별 할인의 합은 주문 할인액과 정확히 같다")
    void createWithCoupon_할인배분_합계일치() {
        // given: 9,000원 + 12,000원 + 1,000원 = 22,000원에 5,000원 할인. 비례 몫은 2045.45, 2727.27, 227.27
        Orders order = Orders.createWithCoupon("20261104-000001", 1L, NOW,
                List.of(new Orders.Line(10L, "A", 9000), new Orders.Line(11L, "B", 12000), new Orders.Line(12L, "C", 1000)),
                77L, 5000);

        // then: 버린 1원은 가장 비싼 B가 받는다
        assertThat(order.getTotalAmount()).isEqualTo(22000);
        assertThat(order.getDiscountAmount()).isEqualTo(5000);
        assertThat(order.getPaidAmount()).isEqualTo(17000);
        assertThat(order.getMemberCouponId()).isEqualTo(77L);
        assertThat(order.getItems()).extracting(OrderItem::getDiscountAmount).containsExactly(2045L, 2728L, 227L);
        assertThat(order.getItems().stream().mapToLong(OrderItem::getPaidAmount).sum()).isEqualTo(17000);
    }

    @Test
    @DisplayName("주문 금액 전부를 할인하면 모든 항목의 결제액이 0원이고, 0원짜리 항목이 있어도 음수가 되지 않는다")
    void createWithCoupon_전액할인_0원항목() {
        // given
        Orders order = Orders.createWithCoupon("20261104-000001", 1L, NOW,
                List.of(new Orders.Line(10L, "A", 3333), new Orders.Line(11L, "무료", 0), new Orders.Line(12L, "C", 6667)),
                77L, 10000);

        // then
        assertThat(order.getPaidAmount()).isZero();
        assertThat(order.getItems()).extracting(OrderItem::getPaidAmount).containsOnly(0L);
    }

    @Test
    @DisplayName("할인액이 0 이하이거나 주문 금액보다 크면 쿠폰 주문을 만들 수 없다")
    void createWithCoupon_잘못된할인액_예외() {
        // given
        List<Orders.Line> lines = List.of(new Orders.Line(10L, "A", 9000));

        // when, then
        assertThatThrownBy(() -> Orders.createWithCoupon("x", 1L, NOW, lines, 77L, 0))
                .extracting("errorCode").isEqualTo(ErrorCode.COUPON_NOT_USABLE);
        assertThatThrownBy(() -> Orders.createWithCoupon("x", 1L, NOW, lines, 77L, 9001))
                .extracting("errorCode").isEqualTo(ErrorCode.COUPON_NOT_USABLE);
    }
}
