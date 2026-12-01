package com.ryu.ebook.user.order.controller;

import com.ryu.ebook.global.exception.BusinessException;
import com.ryu.ebook.payment.service.KakaoPayService;
import com.ryu.ebook.payment.service.PaymentService;
import com.ryu.ebook.user.global.security.LoginMember;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * 카카오페이 결제 화면 흐름.
 *   [결제 화면] POST ready → 카카오페이 결제 화면으로 이동 → 회원이 승인 → GET approve?pg_token=... 으로 돌아옴
 * 돌아오는 요청(approve, cancel, fail)은 카카오페이가 브라우저를 보내 주는 GET이라 CSRF 토큰이 없습니다.
 * 그래서 이 요청만으로 결제가 되지 않게 합니다: 로그인한 본인의 주문인지 확인하고, 카카오페이가 준 pg_token이 있어야
 * 최종 승인됩니다. 세션 쿠키는 SameSite=Lax라 이런 화면 이동(GET)에는 함께 전송됩니다.
 */
@Controller
@RequiredArgsConstructor
@RequestMapping("/orders/{orderNo}/payment/kakaopay")
public class KakaoPayViewController {

    private final KakaoPayService kakaoPayService;

    @PostMapping("/ready")
    public String ready(@AuthenticationPrincipal LoginMember loginMember, @PathVariable String orderNo,
            RedirectAttributes redirectAttributes) {
        try {
            KakaoPayService.ReadyOutcome outcome = kakaoPayService.ready(loginMember.getMemberId(), orderNo);
            // 주소는 카카오페이 응답에서 받은 것만 씁니다. 요청 파라미터로 받은 주소로는 보내지 않습니다.
            return outcome.alreadyPaid() ? "redirect:/orders/" + orderNo + "/complete" : "redirect:" + outcome.redirectUrl();
        } catch (BusinessException e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/orders/" + orderNo + "/payment";
        }
    }

    @GetMapping("/approve")
    public String approve(@AuthenticationPrincipal LoginMember loginMember, @PathVariable String orderNo,
            @RequestParam(name = "pg_token", required = false) String pgToken, RedirectAttributes redirectAttributes) {
        try {
            PaymentService.PaymentOutcome outcome = kakaoPayService.approve(loginMember.getMemberId(), orderNo, pgToken);
            if (outcome.approved()) {
                return "redirect:/orders/" + orderNo + "/complete";
            }
            redirectAttributes.addFlashAttribute("errorMessage", "결제에 실패했습니다. " + outcome.failReason());
            return "redirect:/orders/" + orderNo + "/payment";
        } catch (BusinessException e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/orders/" + orderNo;
        }
    }

    // 회원이 카카오페이 화면에서 결제를 그만뒀습니다. 주문은 결제 대기로 남아 다시 결제할 수 있습니다.
    @GetMapping("/cancel")
    public String cancel(@PathVariable String orderNo, RedirectAttributes redirectAttributes) {
        redirectAttributes.addFlashAttribute("errorMessage", "카카오페이 결제를 취소했습니다. 다시 결제할 수 있습니다.");
        return "redirect:/orders/" + orderNo + "/payment";
    }

    @GetMapping("/fail")
    public String fail(@AuthenticationPrincipal LoginMember loginMember, @PathVariable String orderNo,
            RedirectAttributes redirectAttributes) {
        try {
            kakaoPayService.fail(loginMember.getMemberId(), orderNo);
            redirectAttributes.addFlashAttribute("errorMessage", "카카오페이 결제가 완료되지 않았습니다. 다시 시도해 주세요.");
            return "redirect:/orders/" + orderNo + "/payment";
        } catch (BusinessException e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/orders/" + orderNo;
        }
    }
}
