package com.ryu.ebook.payment.kakaopay;

/**
 * 카카오페이 서버에 연결하지 못했습니다(연결 거부, 연결 시간 초과).
 * 요청이 카카오페이에 닿지 않은 것이 확실한 경우에만 던집니다. 그래서 다시 보내도 결제가 두 번 처리될 일이 없습니다.
 */
public class KakaoPayConnectException extends RuntimeException {

    public KakaoPayConnectException(Throwable cause) {
        super("카카오페이 서버에 연결하지 못했습니다.", cause);
    }
}
