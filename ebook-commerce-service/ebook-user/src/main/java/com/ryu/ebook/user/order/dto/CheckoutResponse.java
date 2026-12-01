package com.ryu.ebook.user.order.dto;

import com.ryu.ebook.ebook.domain.Ebook;
import com.ryu.ebook.order.service.OrderService;
import java.util.List;
import java.util.function.Function;

// coupons: 이 주문 금액에 쓸 수 있는 내 쿠폰과 각각의 할인액(할인이 큰 순서)
public record CheckoutResponse(List<Line> lines, long totalAmount, List<CouponOption> coupons) {

    public static CheckoutResponse of(List<Ebook> ebooks, Function<Long, List<OrderService.UsableCoupon>> usableCoupons) {
        List<Line> lines = ebooks.stream().map(e -> new Line(e.getId(), e.getTitle(), e.getPrice(), e.getSalePrice())).toList();
        long totalAmount = lines.stream().mapToLong(Line::salePrice).sum();
        List<CouponOption> coupons = usableCoupons.apply(totalAmount).stream()
                .map(c -> new CouponOption(c.memberCouponId(), c.name(), c.discountAmount())).toList();
        return new CheckoutResponse(lines, totalAmount, coupons);
    }

    public record CouponOption(Long memberCouponId, String name, long discountAmount) {
    }

    public record Line(Long ebookId, String title, long price, long salePrice) {
    }
}
