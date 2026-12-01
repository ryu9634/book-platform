package com.ryu.ebook.coupon.domain;

import com.ryu.ebook.global.common.BaseTimeEntity;
import com.ryu.ebook.global.exception.BusinessException;
import com.ryu.ebook.global.exception.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 회원이 받은 쿠폰 한 장. 쿠폰과 회원은 다른 애그리거트라 ID로만 참조합니다.
@Getter
@Entity
@Table(name = "MEMBER_COUPON")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MemberCoupon extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "MEMBER_COUPON_SEQ_GENERATOR")
    @SequenceGenerator(name = "MEMBER_COUPON_SEQ_GENERATOR", sequenceName = "MEMBER_COUPON_SEQ", allocationSize = 50)
    @Column(name = "MEMBER_COUPON_ID")
    private Long id;

    @Column(nullable = false)
    private Long couponId;

    @Column(nullable = false)
    private Long memberId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MemberCouponStatus status;

    private LocalDateTime usedAt;

    private MemberCoupon(Long couponId, Long memberId) {
        this.couponId = couponId;
        this.memberId = memberId;
        this.status = MemberCouponStatus.AVAILABLE;
    }

    public static MemberCoupon issue(Long couponId, Long memberId) {
        return new MemberCoupon(couponId, memberId);
    }

    public boolean isOwnedBy(Long memberId) {
        return this.memberId.equals(memberId);
    }

    public boolean isAvailable() {
        return status == MemberCouponStatus.AVAILABLE;
    }

    public void use(LocalDateTime now) {
        if (!isAvailable()) {
            throw new BusinessException(ErrorCode.COUPON_NOT_USABLE, "이미 사용했거나 만료된 쿠폰입니다.");
        }
        this.status = MemberCouponStatus.USED;
        this.usedAt = now;
    }

    // 쿠폰을 쓴 주문이 결제 전에 취소되면 다시 쓸 수 있게 되돌립니다.
    public void restore() {
        if (status == MemberCouponStatus.USED) {
            this.status = MemberCouponStatus.AVAILABLE;
            this.usedAt = null;
        }
    }
}
