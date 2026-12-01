package com.ryu.ebook.admin.coupon.controller;

import com.ryu.ebook.admin.coupon.dto.CouponForm;
import com.ryu.ebook.admin.coupon.service.CouponAdminService;
import com.ryu.ebook.global.exception.BusinessException;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequiredArgsConstructor
@RequestMapping("/admin/coupons")
public class CouponAdminViewController {

    private final CouponAdminService couponAdminService;

    // active: true면 지금 발급 중인 쿠폰만, false면 끝났거나 멈춘 쿠폰만, 비우면 전부
    @GetMapping
    public String list(@RequestParam(required = false) Boolean active, @RequestParam(required = false) String keyword,
            Pageable pageable, Model model) {
        model.addAttribute("page", couponAdminService.search(active, keyword, pageable));
        model.addAttribute("active", active);
        model.addAttribute("keyword", keyword);
        return "admin/coupon/list";
    }

    @GetMapping("/new")
    public String createForm(Model model) {
        model.addAttribute("couponForm", new CouponForm());
        return "admin/coupon/form";
    }

    @PostMapping
    public String create(@Valid @ModelAttribute("couponForm") CouponForm couponForm, BindingResult bindingResult,
            RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            return "admin/coupon/form";
        }
        try {
            couponAdminService.create(couponForm);
        } catch (BusinessException e) {
            bindingResult.reject(e.getErrorCode().getCode(), e.getMessage());
            return "admin/coupon/form";
        }
        redirectAttributes.addFlashAttribute("message", "쿠폰을 만들었습니다.");
        return "redirect:/admin/coupons";
    }

    @PostMapping("/{couponId}/stop")
    public String stop(@PathVariable Long couponId, RedirectAttributes redirectAttributes) {
        couponAdminService.stop(couponId);
        redirectAttributes.addFlashAttribute("message", "쿠폰 발급을 중지했습니다.");
        return "redirect:/admin/coupons";
    }
}
