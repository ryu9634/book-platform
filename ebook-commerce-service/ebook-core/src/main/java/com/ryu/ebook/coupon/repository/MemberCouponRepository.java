package com.ryu.ebook.coupon.repository;

import com.ryu.ebook.coupon.domain.MemberCoupon;
import com.ryu.ebook.coupon.domain.MemberCouponStatus;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MemberCouponRepository extends JpaRepository<MemberCoupon, Long> {

    boolean existsByCouponIdAndMemberId(Long couponId, Long memberId);

    long countByCouponId(Long couponId);

    List<MemberCoupon> findByMemberIdAndStatus(Long memberId, MemberCouponStatus status);

    // 주문에 쓰기 직전에 회원 쿠폰 행을 잠급니다. 같은 쿠폰으로 주문 두 건이 동시에 들어와도 한 건만 쓰게 합니다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select mc from MemberCoupon mc where mc.id = :memberCouponId")
    Optional<MemberCoupon> findByIdForUpdate(@Param("memberCouponId") Long memberCouponId);

    @Query("""
            select new com.ryu.ebook.coupon.repository.MemberCouponView(mc.id, c.id, c.name, c.discountType,
                   c.discountValue, c.minOrderAmount, c.maxDiscountAmount, c.validFrom, c.validTo, mc.status, mc.usedAt)
            from MemberCoupon mc join Coupon c on c.id = mc.couponId
            where mc.memberId = :memberId
            order by mc.id desc
            """)
    List<MemberCouponView> findViewsByMemberId(@Param("memberId") Long memberId);
}
