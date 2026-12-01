package com.ryu.ebook.admin.coupon.controller;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ryu.ebook.admin.coupon.dto.AdminCouponResponse;
import com.ryu.ebook.admin.coupon.service.CouponAdminService;
import com.ryu.ebook.admin.support.AdminWebSecurityTest;
import com.ryu.ebook.coupon.domain.CouponStatus;
import com.ryu.ebook.coupon.domain.DiscountType;
import com.ryu.ebook.global.exception.BusinessException;
import com.ryu.ebook.global.exception.ErrorCode;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.domain.PageImpl;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(CouponAdminViewController.class)
@AdminWebSecurityTest
class CouponAdminViewControllerTest {

    private static final LocalDateTime FROM = LocalDateTime.of(2026, 11, 1, 0, 0);

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    CouponAdminService couponAdminService;

    @Test
    @DisplayName("목록은 할인, 발급 수량, 상태를 보여 주고 발급 중인 쿠폰에만 중지 버튼이 있다")
    void list_화면() throws Exception {
        // given
        given(couponAdminService.search(any(), any(), any())).willReturn(new PageImpl<>(List.of(
                new AdminCouponResponse(1L, "선착순 쿠폰", DiscountType.RATE, 10, 10000, 5000L, FROM, FROM.plusMonths(1),
                        100, 37, CouponStatus.ACTIVE, true),
                new AdminCouponResponse(2L, "멈춘 쿠폰", DiscountType.FIXED, 3000, 0, null, FROM, FROM.plusMonths(1),
                        null, 5, CouponStatus.STOPPED, false))));

        // when, then
        mockMvc.perform(get("/admin/coupons").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("10% (최대 5,000원)")))
                .andExpect(content().string(containsString("37 / 100")))
                .andExpect(content().string(containsString("5 / 제한 없음")))
                .andExpect(content().string(containsString("/admin/coupons/1/stop")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("/admin/coupons/2/stop"))));
    }

    @Test
    @DisplayName("필수 값이 빠지면 만들지 않고 폼에 오류를 보여 준다")
    void create_필수값누락() throws Exception {
        // when, then
        mockMvc.perform(post("/admin/coupons").with(user("admin").roles("ADMIN")).with(csrf()).param("name", ""))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("couponForm", "name", "discountValue", "validFrom", "validTo"));
        verify(couponAdminService, never()).create(any());
    }

    @Test
    @DisplayName("쿠폰을 만들면 목록으로 가고, 엔티티 규칙에 걸리면 폼에 이유를 보여 준다")
    void create_성공_규칙위반() throws Exception {
        // given: 첫 요청은 성공, 두 번째 요청은 정률 100% 초과로 거부
        given(couponAdminService.create(any())).willReturn(1L)
                .willThrow(new BusinessException(ErrorCode.INVALID_COUPON, "할인 값은 정액이면 1원 이상, 정률이면 1~100%여야 합니다."));

        // when, then
        mockMvc.perform(validForm().param("discountValue", "3000"))
                .andExpect(redirectedUrl("/admin/coupons"))
                .andExpect(flash().attribute("message", "쿠폰을 만들었습니다."));
        mockMvc.perform(validForm().param("discountType", "RATE").param("discountValue", "150"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("정률이면 1~100%여야 합니다.")));
    }

    @Test
    @DisplayName("일반 회원은 쿠폰 관리 화면에 들어갈 수 없다")
    void list_일반회원_거부() throws Exception {
        // when, then
        mockMvc.perform(get("/admin/coupons").with(user("member").roles("USER"))).andExpect(status().isForbidden());
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder validForm() {
        return post("/admin/coupons").with(user("admin").roles("ADMIN")).with(csrf())
                .param("name", "선착순 쿠폰").param("minOrderAmount", "0")
                .param("validFrom", "2026-11-01T00:00").param("validTo", "2026-12-01T00:00");
    }
}
