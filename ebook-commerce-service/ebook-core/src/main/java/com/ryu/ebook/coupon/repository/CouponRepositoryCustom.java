package com.ryu.ebook.coupon.repository;

import com.ryu.ebook.coupon.domain.Coupon;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface CouponRepositoryCustom {

    // 관리자 목록. active가 true면 지금 발급 중인 쿠폰만, false면 그렇지 않은 쿠폰만, null이면 전부입니다.
    Page<Coupon> searchForAdmin(Boolean active, String keyword, LocalDateTime now, Pageable pageable);

    // 회원이 지금 받을 수 있는 쿠폰: 발급 중, 기간 안, 수량 남음, 아직 받지 않음. 곧 끝나는 쿠폰부터입니다.
    List<Coupon> findIssuableFor(Long memberId, LocalDateTime now);
}
