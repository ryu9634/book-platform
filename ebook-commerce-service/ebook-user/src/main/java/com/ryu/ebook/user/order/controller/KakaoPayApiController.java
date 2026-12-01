package com.ryu.ebook.user.order.controller;

import com.ryu.ebook.global.common.ApiResponse;
import com.ryu.ebook.payment.service.KakaoPayService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/orders/{orderNo}/payment/kakaopay")
public class KakaoPayApiController {

    private final KakaoPayService kakaoPayService;

    // 결제 준비. 클라이언트는 응답의 redirectUrl(카카오페이 결제 화면)을 엽니다.
    // 승인은 카카오페이가 회원의 브라우저를 회원 앱 화면(/orders/{orderNo}/payment/kakaopay/approve)으로 돌려보내며 처리됩니다.
    @PostMapping("/ready")
    public ApiResponse<KakaoPayService.ReadyOutcome> ready(@AuthenticationPrincipal Jwt jwt, @PathVariable String orderNo) {
        return ApiResponse.ok(kakaoPayService.ready(Long.valueOf(jwt.getSubject()), orderNo));
    }
}
