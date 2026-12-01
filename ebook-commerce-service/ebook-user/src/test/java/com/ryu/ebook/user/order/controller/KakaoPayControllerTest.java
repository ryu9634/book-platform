package com.ryu.ebook.user.order.controller;

import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ryu.ebook.global.exception.BusinessException;
import com.ryu.ebook.global.exception.ErrorCode;
import com.ryu.ebook.member.MemberFixture;
import com.ryu.ebook.payment.service.KakaoPayService;
import com.ryu.ebook.payment.service.PaymentService;
import com.ryu.ebook.user.global.security.LoginMember;
import com.ryu.ebook.user.support.WebSecurityTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = {KakaoPayViewController.class, KakaoPayApiController.class})
@WebSecurityTest
class KakaoPayControllerTest {

    private static final String BASE = "/orders/20261201-000001/payment/kakaopay";

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    KakaoPayService kakaoPayService;

    private LoginMember loginMember;

    @BeforeEach
    void setUp() {
        loginMember = LoginMember.from(MemberFixture.activeMember());
        ReflectionTestUtils.setField(loginMember, "memberId", 5L);
    }

    @Test
    @DisplayName("준비하면 카카오페이 결제 화면으로 보내고, 결제할 금액이 없으면 바로 완료 화면으로 보낸다")
    void ready_카카오페이화면으로() throws Exception {
        // given
        given(kakaoPayService.ready(5L, "20261201-000001"))
                .willReturn(new KakaoPayService.ReadyOutcome("https://online-pay.kakao.com/mockup/pc", false))
                .willReturn(new KakaoPayService.ReadyOutcome(null, true));

        // when, then
        mockMvc.perform(post(BASE + "/ready").with(user(loginMember)).with(csrf()))
                .andExpect(redirectedUrl("https://online-pay.kakao.com/mockup/pc"));
        mockMvc.perform(post(BASE + "/ready").with(user(loginMember)).with(csrf()))
                .andExpect(redirectedUrl("/orders/20261201-000001/complete"));
    }

    @Test
    @DisplayName("준비에 실패하면 결제 화면으로 돌아가 사유를 보여 주고, CSRF 토큰이 없는 준비 요청은 처리하지 않는다")
    void ready_실패_CSRF() throws Exception {
        // given
        given(kakaoPayService.ready(5L, "20261201-000001"))
                .willThrow(new BusinessException(ErrorCode.PAYMENT_FAILED, "카카오페이가 설정되지 않았습니다."));

        // when, then
        mockMvc.perform(post(BASE + "/ready").with(user(loginMember)).with(csrf()))
                .andExpect(redirectedUrl("/orders/20261201-000001/payment"))
                .andExpect(flash().attribute("errorMessage", "결제에 실패했습니다. (카카오페이가 설정되지 않았습니다.)"));
        mockMvc.perform(post(BASE + "/ready").with(user(loginMember))).andExpect(status().is3xxRedirection());
        verify(kakaoPayService).ready(5L, "20261201-000001");
    }

    @Test
    @DisplayName("승인하고 돌아오면 pg_token으로 최종 승인해 완료 화면으로, 거절되면 결제 화면으로 돌아가 사유를 보여 준다")
    void approve_승인_거절() throws Exception {
        // given
        given(kakaoPayService.approve(5L, "20261201-000001", "token-ok")).willReturn(new PaymentService.PaymentOutcome(true, null));
        given(kakaoPayService.approve(5L, "20261201-000001", "token-rejected"))
                .willReturn(new PaymentService.PaymentOutcome(false, "결제 한도를 초과했습니다."));

        // when, then
        mockMvc.perform(get(BASE + "/approve").param("pg_token", "token-ok").with(user(loginMember)))
                .andExpect(redirectedUrl("/orders/20261201-000001/complete"));
        mockMvc.perform(get(BASE + "/approve").param("pg_token", "token-rejected").with(user(loginMember)))
                .andExpect(redirectedUrl("/orders/20261201-000001/payment"))
                .andExpect(flash().attribute("errorMessage", "결제에 실패했습니다. 결제 한도를 초과했습니다."));
    }

    @Test
    @DisplayName("이미 결제된 주문으로 다시 돌아오면 주문 상세로 보내 사유를 보여 준다")
    void approve_이미결제됨() throws Exception {
        // given
        given(kakaoPayService.approve(5L, "20261201-000001", "token")).willThrow(new BusinessException(ErrorCode.ORDER_NOT_PENDING));

        // when, then
        mockMvc.perform(get(BASE + "/approve").param("pg_token", "token").with(user(loginMember)))
                .andExpect(redirectedUrl("/orders/20261201-000001"));
    }

    @Test
    @DisplayName("카카오페이 화면에서 취소하면 안내만 하고, 실패하면 결제 실패로 기록한 뒤 결제 화면으로 돌아간다")
    void cancel_fail() throws Exception {
        // when, then
        mockMvc.perform(get(BASE + "/cancel").with(user(loginMember)))
                .andExpect(redirectedUrl("/orders/20261201-000001/payment"));
        verify(kakaoPayService, never()).fail(5L, "20261201-000001");

        mockMvc.perform(get(BASE + "/fail").with(user(loginMember)))
                .andExpect(redirectedUrl("/orders/20261201-000001/payment"));
        verify(kakaoPayService).fail(5L, "20261201-000001");
    }

    @Test
    @DisplayName("로그인하지 않고 승인 주소로 들어오면 승인하지 않고 로그인 화면으로 보낸다")
    void approve_비로그인_승인안함() throws Exception {
        // when, then
        mockMvc.perform(get(BASE + "/approve").param("pg_token", "token")).andExpect(status().is3xxRedirection());
        verify(kakaoPayService, never()).approve(5L, "20261201-000001", "token");
    }

    @Test
    @DisplayName("API 준비는 결제 화면 주소를 돌려주고, 카카오페이가 꺼져 있으면 402로 사유를 알린다")
    void ready_API() throws Exception {
        // given
        given(kakaoPayService.ready(5L, "20261201-000001"))
                .willReturn(new KakaoPayService.ReadyOutcome("https://online-pay.kakao.com/mockup/pc", false));
        willThrow(new BusinessException(ErrorCode.PAYMENT_FAILED, "카카오페이가 설정되지 않았습니다."))
                .given(kakaoPayService).ready(5L, "20261201-000002");

        // when, then
        mockMvc.perform(post("/api/v1" + BASE + "/ready")
                        .with(jwt().jwt(j -> j.subject("5")).authorities(new SimpleGrantedAuthority("ROLE_USER"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.redirectUrl").value("https://online-pay.kakao.com/mockup/pc"))
                .andExpect(jsonPath("$.data.alreadyPaid").value(false));
        mockMvc.perform(post("/api/v1/orders/20261201-000002/payment/kakaopay/ready")
                        .with(jwt().jwt(j -> j.subject("5")).authorities(new SimpleGrantedAuthority("ROLE_USER"))))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.error.code").value("P002"));
    }
}
