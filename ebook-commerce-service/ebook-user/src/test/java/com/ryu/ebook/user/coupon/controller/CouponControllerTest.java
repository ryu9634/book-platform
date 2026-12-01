package com.ryu.ebook.user.coupon.controller;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ryu.ebook.coupon.domain.DiscountType;
import com.ryu.ebook.global.exception.BusinessException;
import com.ryu.ebook.global.exception.ErrorCode;
import com.ryu.ebook.member.MemberFixture;
import com.ryu.ebook.user.coupon.dto.CouponResponse;
import com.ryu.ebook.user.coupon.dto.MyCouponResponse;
import com.ryu.ebook.user.coupon.service.CouponService;
import com.ryu.ebook.user.global.security.LoginMember;
import com.ryu.ebook.user.support.WebSecurityTest;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = {CouponViewController.class, CouponApiController.class})
@WebSecurityTest
class CouponControllerTest {

    private static final LocalDateTime VALID_TO = LocalDateTime.of(2026, 12, 1, 0, 0);

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    CouponService couponService;

    private LoginMember loginMember;

    @BeforeEach
    void setUp() {
        loginMember = LoginMember.from(MemberFixture.activeMember());
        ReflectionTestUtils.setField(loginMember, "memberId", 5L);
    }

    @Test
    @DisplayName("쿠폰 화면은 받을 수 있는 쿠폰과 내 쿠폰을 할인 문구, 상태와 함께 보여 준다")
    void coupons_화면() throws Exception {
        // given
        given(couponService.issuable(5L)).willReturn(List.of(
                new CouponResponse(1L, "신규 가입 쿠폰", DiscountType.RATE, 10, 10000, 5000L, VALID_TO, 7)));
        given(couponService.myCoupons(5L)).willReturn(List.of(
                new MyCouponResponse(9L, "첫 구매 쿠폰", DiscountType.FIXED, 3000, 0, null, VALID_TO,
                        MyCouponResponse.State.USABLE, null)));

        // when, then
        mockMvc.perform(get("/coupons").with(user(loginMember)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("신규 가입 쿠폰")))
                .andExpect(content().string(containsString("10% 할인 (최대 5,000원)")))
                .andExpect(content().string(containsString("7장")))
                .andExpect(content().string(containsString("3,000원 할인")))
                .andExpect(content().string(containsString("사용 가능")));
    }

    @Test
    @DisplayName("쿠폰을 받으면 쿠폰 화면으로 돌아가 안내하고, 소진됐으면 이유를 보여 준다")
    void issue_화면() throws Exception {
        // given
        given(couponService.issue(5L, 1L)).willReturn(9L);
        given(couponService.issue(5L, 2L)).willThrow(new BusinessException(ErrorCode.COUPON_SOLD_OUT));

        // when, then
        mockMvc.perform(post("/coupons/1/issue").with(user(loginMember)).with(csrf()))
                .andExpect(redirectedUrl("/coupons"))
                .andExpect(flash().attribute("message", "쿠폰을 받았습니다."));
        mockMvc.perform(post("/coupons/2/issue").with(user(loginMember)).with(csrf()))
                .andExpect(redirectedUrl("/coupons"))
                .andExpect(flash().attribute("errorMessage", "준비한 쿠폰이 모두 발급되었습니다."));
    }

    @Test
    @DisplayName("로그인하지 않으면 쿠폰 화면 대신 로그인 화면으로 보낸다")
    void coupons_비로그인_로그인화면() throws Exception {
        // when, then
        mockMvc.perform(get("/coupons")).andExpect(status().is3xxRedirection());
    }

    @Test
    @DisplayName("API로 쿠폰을 받으면 201과 회원 쿠폰 ID를, 이미 받았으면 409와 에러 코드를 응답한다")
    void issue_API() throws Exception {
        // given
        given(couponService.issue(5L, 1L)).willReturn(9L);
        given(couponService.issue(5L, 2L)).willThrow(new BusinessException(ErrorCode.DUPLICATE_COUPON));

        // when, then
        mockMvc.perform(post("/api/v1/coupons/1/issue")
                        .with(jwt().jwt(j -> j.subject("5")).authorities(new SimpleGrantedAuthority("ROLE_USER"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.memberCouponId").value(9));
        mockMvc.perform(post("/api/v1/coupons/2/issue")
                        .with(jwt().jwt(j -> j.subject("5")).authorities(new SimpleGrantedAuthority("ROLE_USER"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("CP005"));
        mockMvc.perform(post("/api/v1/coupons/1/issue")).andExpect(status().isUnauthorized());
    }
}
