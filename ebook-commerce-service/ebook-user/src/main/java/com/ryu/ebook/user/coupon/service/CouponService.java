package com.ryu.ebook.user.coupon.service;

import com.ryu.ebook.coupon.domain.Coupon;
import com.ryu.ebook.coupon.domain.MemberCoupon;
import com.ryu.ebook.coupon.repository.CouponRepository;
import com.ryu.ebook.coupon.repository.MemberCouponRepository;
import com.ryu.ebook.global.exception.BusinessException;
import com.ryu.ebook.global.exception.ErrorCode;
import com.ryu.ebook.user.coupon.dto.CouponResponse;
import com.ryu.ebook.user.coupon.dto.MyCouponResponse;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CouponService {

    private final CouponRepository couponRepository;
    private final MemberCouponRepository memberCouponRepository;
    private final Clock clock;

    public List<CouponResponse> issuable(Long memberId) {
        return couponRepository.findIssuableFor(memberId, LocalDateTime.now(clock)).stream()
                .map(CouponResponse::from).toList();
    }

    public List<MyCouponResponse> myCoupons(Long memberId) {
        LocalDateTime now = LocalDateTime.now(clock);
        return memberCouponRepository.findViewsByMemberId(memberId).stream()
                .map(view -> MyCouponResponse.from(view, now)).toList();
    }

    /**
     * 쿠폰 발급(선착순). 발급 수량은 여러 요청이 동시에 올리는 값이고 한 장도 더 나가면 안 되므로 비관적 락을 씁니다.
     * 쿠폰 행을 잠근 뒤에 남은 수량을 확인하므로, 동시에 요청한 사람들은 한 명씩 차례로 확인하고 받습니다.
     * 같은 회원의 중복 발급은 먼저 조회로 걸러 내고, 그 사이를 빠져나간 동시 요청은 (COUPON_ID, MEMBER_ID) UNIQUE 제약이 막습니다.
     */
    @Transactional
    public Long issue(Long memberId, Long couponId) {
        Coupon coupon = couponRepository.findByIdForUpdate(couponId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COUPON_NOT_FOUND));
        if (memberCouponRepository.existsByCouponIdAndMemberId(couponId, memberId)) {
            throw new BusinessException(ErrorCode.DUPLICATE_COUPON);
        }
        coupon.issue(LocalDateTime.now(clock));
        Long memberCouponId = memberCouponRepository.save(MemberCoupon.issue(couponId, memberId)).getId();
        log.info("coupon issued. couponId={}, memberId={}, issuedCount={}", couponId, memberId, coupon.getIssuedCount());
        return memberCouponId;
    }
}
