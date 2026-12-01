package com.ryu.ebook.coupon.repository;

import com.ryu.ebook.coupon.domain.MemberCoupon;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MemberCouponRepository extends JpaRepository<MemberCoupon, Long> {

    boolean existsByCouponIdAndMemberId(Long couponId, Long memberId);

    long countByCouponId(Long couponId);

    @Query("""
            select new com.ryu.ebook.coupon.repository.MemberCouponView(mc.id, c.id, c.name, c.discountType,
                   c.discountValue, c.minOrderAmount, c.maxDiscountAmount, c.validFrom, c.validTo, mc.status, mc.usedAt)
            from MemberCoupon mc join Coupon c on c.id = mc.couponId
            where mc.memberId = :memberId
            order by mc.id desc
            """)
    List<MemberCouponView> findViewsByMemberId(@Param("memberId") Long memberId);
}
