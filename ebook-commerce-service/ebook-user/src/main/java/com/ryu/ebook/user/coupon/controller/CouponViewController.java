package com.ryu.ebook.user.coupon.controller;

import com.ryu.ebook.global.exception.BusinessException;
import com.ryu.ebook.user.coupon.service.CouponService;
import com.ryu.ebook.user.global.security.LoginMember;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequiredArgsConstructor
public class CouponViewController {

    private final CouponService couponService;

    @GetMapping("/coupons")
    public String coupons(@AuthenticationPrincipal LoginMember loginMember, Model model) {
        model.addAttribute("issuable", couponService.issuable(loginMember.getMemberId()));
        model.addAttribute("myCoupons", couponService.myCoupons(loginMember.getMemberId()));
        return "coupon/list";
    }

    @PostMapping("/coupons/{couponId}/issue")
    public String issue(@AuthenticationPrincipal LoginMember loginMember, @PathVariable Long couponId,
            RedirectAttributes redirectAttributes) {
        try {
            couponService.issue(loginMember.getMemberId(), couponId);
            redirectAttributes.addFlashAttribute("message", "쿠폰을 받았습니다.");
        } catch (BusinessException e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
        } catch (DataIntegrityViolationException e) {
            // 버튼을 연달아 눌러 같은 쿠폰을 동시에 두 번 요청하면 (COUPON_ID, MEMBER_ID) UNIQUE 제약이 막습니다.
            redirectAttributes.addFlashAttribute("errorMessage", "이미 받은 쿠폰입니다.");
        }
        return "redirect:/coupons";
    }
}
