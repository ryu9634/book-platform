package com.ryu.ebook.payment.service;

import com.ryu.ebook.global.exception.BusinessException;
import com.ryu.ebook.global.exception.ErrorCode;
import com.ryu.ebook.payment.gateway.PaymentGateway.PgResult;
import com.ryu.ebook.payment.kakaopay.KakaoPayClient;
import com.ryu.ebook.payment.service.PaymentService.PaymentOutcome;
import com.ryu.ebook.payment.service.PaymentTransactionService.PendingPayment;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 카카오페이 결제 흐름. 테스트 결제(PaymentService)와 원칙은 같습니다: 짧은 조회 → 트랜잭션 밖에서 PG 호출 → 주문을 잠그고 반영.
 * 다른 점은 단계가 둘로 나뉜다는 것입니다.
 *   1) 준비(ready): 카카오페이에 결제를 알리고, 회원을 카카오페이 결제 화면으로 보냅니다.
 *   2) 승인(approve): 회원이 승인하고 돌아오면 받은 pg_token으로 최종 승인합니다.
 * 이 클래스에는 @Transactional을 붙이지 않습니다. PG 호출 동안 DB 커넥션과 잠금을 잡지 않기 위해서입니다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KakaoPayService {

    private static final String FREE_TID_PREFIX = "FREE-";

    private final PaymentTransactionService transactionService;
    private final KakaoPayClient kakaoPayClient;

    public boolean isAvailable() {
        return kakaoPayClient.isConfigured();
    }

    // 결제 준비. 회원을 보낼 카카오페이 결제 화면 주소를 돌려줍니다.
    public ReadyOutcome ready(Long memberId, String orderNo) {
        PendingPayment pending = requireKakaoPay(transactionService.preparePending(memberId, orderNo));
        if (pending.amount() == 0) {
            // 쿠폰으로 전액 할인된 주문은 PG에 보낼 금액이 없습니다. PG를 거치지 않고 바로 결제 완료로 처리합니다.
            transactionService.apply(orderNo, 0, PgResult.ok(FREE_TID_PREFIX + orderNo));
            return ReadyOutcome.paidWithoutPg();
        }
        KakaoPayClient.ReadyResult ready = kakaoPayClient.ready(orderNo, memberId, pending.itemName(),
                pending.itemCount(), pending.amount());
        transactionService.rememberPgTid(orderNo, ready.tid());
        log.info("kakaopay ready. orderNo={}, tid={}", orderNo, ready.tid());
        return ReadyOutcome.redirect(ready.redirectUrl());
    }

    // 회원이 카카오페이 화면에서 승인하고 돌아왔을 때 최종 승인합니다.
    public PaymentOutcome approve(Long memberId, String orderNo, String pgToken) {
        PendingPayment pending = requireKakaoPay(transactionService.preparePending(memberId, orderNo));
        if (pending.pgTid() == null || pgToken == null || pgToken.isBlank()) {
            throw new BusinessException(ErrorCode.PAYMENT_FAILED, "결제 준비 정보가 없습니다. 결제를 다시 시작해 주세요.");
        }
        PgResult result = kakaoPayClient.approve(pending.pgTid(), orderNo, memberId, pgToken);
        try {
            boolean approved = transactionService.apply(orderNo, pending.amount(), result);
            return approved ? PaymentOutcome.success() : PaymentOutcome.failure(result.failReason());
        } catch (BusinessException e) {
            // 카카오페이는 승인했는데 DB에 반영하지 못했으면(그 사이 주문 취소 등) 승인을 취소합니다(보상 작업).
            if (result.success()) {
                PgResult canceled = kakaoPayClient.cancel(pending.pgTid(), pending.amount());
                log.warn("kakaopay approval compensated. orderNo={}, reason={}, canceled={}", orderNo,
                        e.getErrorCode().getCode(), canceled.success());
            }
            throw e;
        }
    }

    // 회원이 카카오페이 화면에서 실패했을 때(시간 초과 등) 결제 실패로 기록합니다. 주문은 결제 대기로 남아 다시 결제할 수 있습니다.
    public void fail(Long memberId, String orderNo) {
        requireKakaoPay(transactionService.preparePending(memberId, orderNo));
        transactionService.apply(orderNo, 0, PgResult.fail("카카오페이 결제가 완료되지 않았습니다."));
    }

    // PG를 거치지 않은 0원 결제인지. 환불할 때 PG 취소를 건너뜁니다.
    public static boolean isFreeTid(String pgTid) {
        return pgTid != null && pgTid.startsWith(FREE_TID_PREFIX);
    }

    private static PendingPayment requireKakaoPay(PendingPayment pending) {
        if (!pending.kakaoPay()) {
            throw new BusinessException(ErrorCode.PAYMENT_FAILED, "카카오페이로 결제하는 주문이 아닙니다.");
        }
        return pending;
    }

    /**
     * @param redirectUrl 회원을 보낼 카카오페이 결제 화면. alreadyPaid가 true면 null입니다.
     * @param alreadyPaid 결제할 금액이 없어 바로 결제 완료된 경우
     */
    public record ReadyOutcome(String redirectUrl, boolean alreadyPaid) {

        static ReadyOutcome redirect(String url) {
            return new ReadyOutcome(url, false);
        }

        static ReadyOutcome paidWithoutPg() {
            return new ReadyOutcome(null, true);
        }
    }
}
