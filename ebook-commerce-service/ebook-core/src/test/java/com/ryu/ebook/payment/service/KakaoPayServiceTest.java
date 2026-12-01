package com.ryu.ebook.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.ryu.ebook.global.exception.BusinessException;
import com.ryu.ebook.global.exception.ErrorCode;
import com.ryu.ebook.payment.gateway.PaymentGateway.PgResult;
import com.ryu.ebook.payment.kakaopay.KakaoPayClient;
import com.ryu.ebook.payment.service.PaymentTransactionService.PendingPayment;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

class KakaoPayServiceTest {

    private final PaymentTransactionService tx = mock(PaymentTransactionService.class);
    private final KakaoPayClient client = mock(KakaoPayClient.class);
    private final KakaoPayService service = new KakaoPayService(tx, client);

    @Test
    @DisplayName("준비하면 카카오페이가 준 결제 고유번호를 적어 두고 결제 화면 주소를 돌려준다")
    void ready_고유번호저장_주소반환() {
        // given
        given(tx.preparePending(5L, "NO-1")).willReturn(new PendingPayment(41400, true, null, "이펙티브 자바 외 1건", 2));
        given(client.ready("NO-1", 5L, "이펙티브 자바 외 1건", 2, 41400))
                .willReturn(new KakaoPayClient.ReadyResult("T1", "https://pay.test/redirect"));

        // when
        KakaoPayService.ReadyOutcome outcome = service.ready(5L, "NO-1");

        // then
        assertThat(outcome.redirectUrl()).isEqualTo("https://pay.test/redirect");
        assertThat(outcome.alreadyPaid()).isFalse();
        verify(tx).rememberPgTid("NO-1", "T1");
    }

    @Test
    @DisplayName("쿠폰으로 전액 할인된 주문은 카카오페이를 부르지 않고 바로 결제 완료로 처리한다")
    void ready_0원_PG없이완료() {
        // given
        given(tx.preparePending(5L, "NO-1")).willReturn(new PendingPayment(0, true, null, "책", 1));

        // when
        KakaoPayService.ReadyOutcome outcome = service.ready(5L, "NO-1");

        // then
        assertThat(outcome.alreadyPaid()).isTrue();
        ArgumentCaptor<PgResult> result = ArgumentCaptor.forClass(PgResult.class);
        verify(tx).apply(eq("NO-1"), eq(0L), result.capture());
        assertThat(result.getValue().success()).isTrue();
        assertThat(KakaoPayService.isFreeTid(result.getValue().tid())).isTrue();
        verifyNoInteractions(client);
    }

    @Test
    @DisplayName("테스트 결제로 만든 주문은 카카오페이로 결제할 수 없다")
    void ready_다른결제수단_거부() {
        // given
        given(tx.preparePending(5L, "NO-1")).willReturn(new PendingPayment(9000, false, null, "책", 1));

        // when, then
        assertThatThrownBy(() -> service.ready(5L, "NO-1")).extracting("errorCode").isEqualTo(ErrorCode.PAYMENT_FAILED);
        verifyNoInteractions(client);
    }

    @Test
    @DisplayName("승인되면 준비 때 적어 둔 고유번호와 금액으로 주문에 반영한다")
    void approve_성공_반영() {
        // given
        given(tx.preparePending(5L, "NO-1")).willReturn(new PendingPayment(9000, true, "T1", "책", 1));
        given(client.approve("T1", "NO-1", 5L, "pg-token")).willReturn(PgResult.ok("T1"));
        given(tx.apply(eq("NO-1"), eq(9000L), any())).willReturn(true);

        // when, then
        assertThat(service.approve(5L, "NO-1", "pg-token").approved()).isTrue();
        verify(client, never()).cancel(any(), anyLong());
    }

    @Test
    @DisplayName("카카오페이가 거절하면 결제 실패로 기록하고 사유를 돌려준다")
    void approve_거절_실패기록() {
        // given
        given(tx.preparePending(5L, "NO-1")).willReturn(new PendingPayment(9000, true, "T1", "책", 1));
        given(client.approve("T1", "NO-1", 5L, "pg-token")).willReturn(PgResult.fail("결제 한도를 초과했습니다."));
        given(tx.apply(eq("NO-1"), eq(9000L), any())).willReturn(false);

        // when
        PaymentService.PaymentOutcome outcome = service.approve(5L, "NO-1", "pg-token");

        // then
        assertThat(outcome.approved()).isFalse();
        assertThat(outcome.failReason()).isEqualTo("결제 한도를 초과했습니다.");
        verify(client, never()).cancel(any(), anyLong());
    }

    @Test
    @DisplayName("카카오페이는 승인했는데 그 사이 주문이 취소되어 반영하지 못하면 승인을 취소한다 (보상 작업)")
    void approve_반영실패_승인취소() {
        // given
        given(tx.preparePending(5L, "NO-1")).willReturn(new PendingPayment(9000, true, "T1", "책", 1));
        given(client.approve("T1", "NO-1", 5L, "pg-token")).willReturn(PgResult.ok("T1"));
        given(tx.apply(any(), anyLong(), any())).willThrow(new BusinessException(ErrorCode.ORDER_NOT_PENDING));
        given(client.cancel("T1", 9000)).willReturn(PgResult.ok("T1"));

        // when, then
        assertThatThrownBy(() -> service.approve(5L, "NO-1", "pg-token"))
                .extracting("errorCode").isEqualTo(ErrorCode.ORDER_NOT_PENDING);
        InOrder order = inOrder(client);
        order.verify(client).approve("T1", "NO-1", 5L, "pg-token");
        order.verify(client).cancel("T1", 9000);
    }

    @Test
    @DisplayName("준비하지 않았거나 pg_token 없이 돌아온 요청은 카카오페이를 부르지 않고 거부한다")
    void approve_준비정보없음_거부() {
        // given: 준비를 거치지 않아 고유번호가 없다
        given(tx.preparePending(5L, "NO-1")).willReturn(new PendingPayment(9000, true, null, "책", 1));
        given(tx.preparePending(5L, "NO-2")).willReturn(new PendingPayment(9000, true, "T2", "책", 1));

        // when, then
        assertThatThrownBy(() -> service.approve(5L, "NO-1", "pg-token")).extracting("errorCode").isEqualTo(ErrorCode.PAYMENT_FAILED);
        assertThatThrownBy(() -> service.approve(5L, "NO-2", " ")).extracting("errorCode").isEqualTo(ErrorCode.PAYMENT_FAILED);
        verify(client, never()).approve(any(), any(), any(), any());
        verify(tx, never()).apply(any(), anyLong(), any());
    }

    @Test
    @DisplayName("카카오페이 화면에서 실패하고 돌아오면 결제 실패로 기록한다")
    void fail_실패기록() {
        // given
        given(tx.preparePending(5L, "NO-1")).willReturn(new PendingPayment(9000, true, "T1", "책", 1));

        // when
        service.fail(5L, "NO-1");

        // then
        ArgumentCaptor<PgResult> result = ArgumentCaptor.forClass(PgResult.class);
        verify(tx).apply(eq("NO-1"), anyLong(), result.capture());
        assertThat(result.getValue().success()).isFalse();
        verify(client, never()).ready(any(), any(), any(), anyInt(), anyLong());
    }
}
