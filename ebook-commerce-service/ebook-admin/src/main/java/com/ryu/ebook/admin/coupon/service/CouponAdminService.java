package com.ryu.ebook.admin.coupon.service;

import com.ryu.ebook.admin.coupon.dto.AdminCouponResponse;
import com.ryu.ebook.admin.coupon.dto.CouponForm;
import com.ryu.ebook.coupon.domain.Coupon;
import com.ryu.ebook.coupon.repository.CouponRepository;
import com.ryu.ebook.global.exception.BusinessException;
import com.ryu.ebook.global.exception.ErrorCode;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CouponAdminService {

    private final CouponRepository couponRepository;
    private final Clock clock;

    public Page<AdminCouponResponse> search(Boolean active, String keyword, Pageable pageable) {
        LocalDateTime now = LocalDateTime.now(clock);
        String normalized = keyword == null || keyword.isBlank() ? null : keyword.trim();
        return couponRepository.searchForAdmin(active, normalized, now, pageable)
                .map(coupon -> AdminCouponResponse.from(coupon, now));
    }

    @Transactional
    public Long create(CouponForm form) {
        Coupon coupon = couponRepository.save(Coupon.builder()
                .name(form.getName().trim())
                .discountType(form.getDiscountType())
                .discountValue(form.getDiscountValue())
                .minOrderAmount(form.getMinOrderAmount())
                .maxDiscountAmount(form.getMaxDiscountAmount())
                .validFrom(form.getValidFrom())
                .validTo(form.getValidTo())
                .issueLimit(form.getIssueLimit())
                .build());
        log.info("coupon created. couponId={}", coupon.getId());
        return coupon.getId();
    }

    // 쿠폰은 회원이 받은 쿠폰(MEMBER_COUPON)이 참조하므로 지우지 않고 발급만 멈춥니다. 이미 받은 쿠폰은 계속 쓸 수 있습니다.
    @Transactional
    public void stop(Long couponId) {
        Coupon coupon = couponRepository.findById(couponId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COUPON_NOT_FOUND));
        coupon.stop();
        log.info("coupon stopped. couponId={}", couponId);
    }
}
