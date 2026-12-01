package com.ryu.ebook.admin.coupon.dto;

import com.ryu.ebook.coupon.domain.DiscountType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

// 형식만 검증합니다. 정률 1~100%, 기간 순서 같은 규칙은 Coupon 엔티티가 검증합니다.
@Getter
@Setter
@NoArgsConstructor
public class CouponForm {

    @NotBlank(message = "쿠폰 이름을 입력해 주세요.")
    @Size(max = 100, message = "쿠폰 이름은 100자 이하입니다.")
    private String name;

    @NotNull(message = "할인 방식을 골라 주세요.")
    private DiscountType discountType = DiscountType.FIXED;

    @NotNull(message = "할인 값을 입력해 주세요.")
    @Min(value = 1, message = "할인 값은 1 이상입니다.")
    @Max(value = 999_999_999, message = "할인 값이 너무 큽니다.")
    private Long discountValue;

    @NotNull(message = "최소 주문 금액을 입력해 주세요.")
    @Min(value = 0, message = "최소 주문 금액은 0원 이상입니다.")
    @Max(value = 999_999_999, message = "최소 주문 금액이 너무 큽니다.")
    private Long minOrderAmount = 0L;

    @Min(value = 1, message = "최대 할인 금액은 1원 이상입니다.")
    @Max(value = 999_999_999, message = "최대 할인 금액이 너무 큽니다.")
    private Long maxDiscountAmount;

    @NotNull(message = "시작 시각을 입력해 주세요.")
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
    private LocalDateTime validFrom;

    @NotNull(message = "종료 시각을 입력해 주세요.")
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
    private LocalDateTime validTo;

    @Min(value = 1, message = "발급 수량은 1장 이상입니다.")
    @Max(value = 1_000_000, message = "발급 수량이 너무 큽니다.")
    private Integer issueLimit;
}
