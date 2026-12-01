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
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 쿠폰 정의. 회원이 받은 쿠폰 한 장은 MemberCoupon입니다.
@Getter
@Entity
@Table(name = "COUPON")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Coupon extends BaseTimeEntity {

    private static final int MAX_RATE = 100;

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "COUPON_SEQ_GENERATOR")
    @SequenceGenerator(name = "COUPON_SEQ_GENERATOR", sequenceName = "COUPON_SEQ", allocationSize = 50)
    @Column(name = "COUPON_ID")
    private Long id;

    @Column(nullable = false, length = 100)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private DiscountType discountType;

    // FIXED면 원, RATE면 퍼센트(1~100)
    @Column(nullable = false)
    private long discountValue;

    @Column(nullable = false)
    private long minOrderAmount;

    // 정률 쿠폰의 할인 상한. null이면 상한이 없습니다.
    private Long maxDiscountAmount;

    @Column(nullable = false)
    private LocalDateTime validFrom;

    @Column(nullable = false)
    private LocalDateTime validTo;

    // 발급 가능한 전체 수량. null이면 제한이 없습니다.
    private Integer issueLimit;

    @Column(nullable = false)
    private int issuedCount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CouponStatus status;

    @Builder
    private Coupon(String name, DiscountType discountType, long discountValue, long minOrderAmount,
            Long maxDiscountAmount, LocalDateTime validFrom, LocalDateTime validTo, Integer issueLimit) {
        validate(discountType, discountValue, minOrderAmount, maxDiscountAmount, validFrom, validTo, issueLimit);
        this.name = name;
        this.discountType = discountType;
        this.discountValue = discountValue;
        this.minOrderAmount = minOrderAmount;
        // 정액 쿠폰은 할인액이 곧 상한이라 따로 두지 않습니다.
        this.maxDiscountAmount = discountType == DiscountType.RATE ? maxDiscountAmount : null;
        this.validFrom = validFrom;
        this.validTo = validTo;
        this.issueLimit = issueLimit;
        this.issuedCount = 0;
        this.status = CouponStatus.ACTIVE;
    }

    // 발급 한 건을 반영합니다. 수량을 올리므로 쿠폰 행을 잠근 상태(SELECT ... FOR UPDATE)에서 불러야 합니다.
    public void issue(LocalDateTime now) {
        if (status != CouponStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.COUPON_NOT_ISSUABLE, "발급이 중지된 쿠폰입니다.");
        }
        if (now.isBefore(validFrom) || !now.isBefore(validTo)) {
            throw new BusinessException(ErrorCode.COUPON_NOT_ISSUABLE, "발급 기간이 아닙니다.");
        }
        if (isSoldOut()) {
            throw new BusinessException(ErrorCode.COUPON_SOLD_OUT);
        }
        this.issuedCount++;
    }

    public void stop() {
        this.status = CouponStatus.STOPPED;
    }

    public boolean isSoldOut() {
        return issueLimit != null && issuedCount >= issueLimit;
    }

    // 지금 새로 받을 수 있는 쿠폰인지(목록 표시용). 실제 발급 판단은 issue()가 합니다.
    public boolean isIssuableAt(LocalDateTime now) {
        return status == CouponStatus.ACTIVE && !now.isBefore(validFrom) && now.isBefore(validTo) && !isSoldOut();
    }

    // 사용 기간 안인지. 발급을 멈춘(STOPPED) 쿠폰도 이미 받은 것은 기간 안에 쓸 수 있습니다.
    public boolean isUsableAt(LocalDateTime now) {
        return !now.isBefore(validFrom) && now.isBefore(validTo);
    }

    /**
     * 주문 금액에 이 쿠폰을 쓰면 깎이는 금액. 최소 주문 금액에 못 미치면 0입니다.
     * 정률은 원 미만을 버리고 상한을 적용합니다. 어떤 경우에도 주문 금액보다 많이 깎지 않습니다.
     */
    public long discountFor(long orderAmount) {
        if (orderAmount < minOrderAmount) {
            return 0;
        }
        long discount = discountType == DiscountType.FIXED ? discountValue : orderAmount * discountValue / MAX_RATE;
        if (maxDiscountAmount != null) {
            discount = Math.min(discount, maxDiscountAmount);
        }
        return Math.min(discount, orderAmount);
    }

    private static void validate(DiscountType discountType, long discountValue, long minOrderAmount,
            Long maxDiscountAmount, LocalDateTime validFrom, LocalDateTime validTo, Integer issueLimit) {
        if (discountValue <= 0 || (discountType == DiscountType.RATE && discountValue > MAX_RATE)) {
            throw new BusinessException(ErrorCode.INVALID_COUPON, "할인 값은 정액이면 1원 이상, 정률이면 1~100%여야 합니다.");
        }
        if (minOrderAmount < 0 || (maxDiscountAmount != null && maxDiscountAmount <= 0)) {
            throw new BusinessException(ErrorCode.INVALID_COUPON, "최소 주문 금액은 0원 이상, 최대 할인 금액은 1원 이상이어야 합니다.");
        }
        if (!validFrom.isBefore(validTo)) {
            throw new BusinessException(ErrorCode.INVALID_COUPON, "종료 시각은 시작 시각보다 뒤여야 합니다.");
        }
        if (issueLimit != null && issueLimit <= 0) {
            throw new BusinessException(ErrorCode.INVALID_COUPON, "발급 수량은 1장 이상이어야 합니다.");
        }
    }
}
