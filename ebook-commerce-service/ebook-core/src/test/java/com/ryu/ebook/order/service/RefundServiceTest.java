package com.ryu.ebook.order.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.ryu.ebook.global.exception.ErrorCode;
import com.ryu.ebook.order.service.RefundTransactionService.RefundTarget;
import com.ryu.ebook.payment.domain.PaymentMethod;
import com.ryu.ebook.payment.gateway.PaymentGateway;
import com.ryu.ebook.payment.gateway.PaymentGateway.PgResult;
import com.ryu.ebook.payment.kakaopay.KakaoPayClient;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class RefundServiceTest {

    private final RefundTransactionService tx = mock(RefundTransactionService.class);
    private final PaymentGateway mockGateway = mock(PaymentGateway.class);
    private final KakaoPayClient kakaoPayClient = mock(KakaoPayClient.class);
    private final RefundService service = new RefundService(tx, mockGateway, kakaoPayClient);

    @Test
    @DisplayName("카카오페이로 결제한 주문의 환불은 카카오페이에 그 항목의 결제액만큼 부분 취소를 요청한다")
    void refund_카카오페이_부분취소() {
        // given
        given(tx.prepareMemberRefund(5L, "NO-1", 100L))
                .willReturn(new RefundTarget("T1", PaymentMethod.KAKAOPAY, 8100, List.of(100L)));
        given(kakaoPayClient.cancel("T1", 8100)).willReturn(PgResult.ok("T1"));

        // when
        service.refundByMember(5L, "NO-1", 100L);

        // then
        verify(kakaoPayClient).cancel("T1", 8100);
        verifyNoInteractions(mockGateway);
        verify(tx).apply("NO-1", List.of(100L), true);
    }

    @Test
    @DisplayName("테스트 결제로 결제한 주문의 환불은 Mock PG에 취소를 요청한다")
    void refund_테스트결제_MockPG() {
        // given
        given(tx.prepareMemberRefund(5L, "NO-1", 100L))
                .willReturn(new RefundTarget("MOCK-1", PaymentMethod.MOCK, 9000, List.of(100L)));
        given(mockGateway.cancel("MOCK-1", 9000)).willReturn(PgResult.ok("MOCK-1"));

        // when
        service.refundByMember(5L, "NO-1", 100L);

        // then
        verify(mockGateway).cancel("MOCK-1", 9000);
        verifyNoInteractions(kakaoPayClient);
    }

    @Test
    @DisplayName("카카오페이가 취소를 거절하면 DB는 건드리지 않는다. 돈이 돌아가지 않았는데 소유권만 사라지면 안 된다")
    void refund_PG취소실패_DB미반영() {
        // given
        given(tx.prepareMemberRefund(5L, "NO-1", 100L))
                .willReturn(new RefundTarget("T1", PaymentMethod.KAKAOPAY, 8100, List.of(100L)));
        given(kakaoPayClient.cancel("T1", 8100)).willReturn(PgResult.fail("취소할 수 없는 결제입니다."));

        // when, then
        assertThatThrownBy(() -> service.refundByMember(5L, "NO-1", 100L))
                .extracting("errorCode").isEqualTo(ErrorCode.EXTERNAL_API_UNAVAILABLE);
        verify(tx, never()).apply(any(), any(), anyBoolean());
    }

    @Test
    @DisplayName("돌려줄 금액이 없는 환불(쿠폰 전액 할인)은 PG를 부르지 않고 DB에만 반영한다")
    void refund_0원_PG호출없음() {
        // given
        given(tx.prepareAdminRefund("NO-1")).willReturn(new RefundTarget("FREE-NO-1", PaymentMethod.KAKAOPAY, 0, List.of(100L)));

        // when
        service.refundAllByAdmin("NO-1");

        // then
        verify(kakaoPayClient, never()).cancel(any(), anyLong());
        verifyNoInteractions(mockGateway);
        verify(tx).apply("NO-1", List.of(100L), false);
    }
}
