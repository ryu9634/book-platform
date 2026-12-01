package com.ryu.ebook.order.service;

import com.ryu.ebook.bookshelf.repository.BookshelfRepository;
import com.ryu.ebook.cart.repository.CartRepository;
import com.ryu.ebook.coupon.domain.Coupon;
import com.ryu.ebook.coupon.domain.MemberCoupon;
import com.ryu.ebook.coupon.domain.MemberCouponStatus;
import com.ryu.ebook.coupon.repository.CouponRepository;
import com.ryu.ebook.coupon.repository.MemberCouponRepository;
import com.ryu.ebook.ebook.domain.Ebook;
import com.ryu.ebook.ebook.repository.EbookRepository;
import com.ryu.ebook.global.exception.BusinessException;
import com.ryu.ebook.global.exception.ErrorCode;
import com.ryu.ebook.global.metrics.ShopMetrics;
import com.ryu.ebook.order.domain.OrderStatus;
import com.ryu.ebook.order.domain.Orders;
import com.ryu.ebook.order.repository.OrdersRepository;
import com.ryu.ebook.payment.domain.PaymentMethod;
import com.ryu.ebook.payment.repository.PaymentRepository;
import com.ryu.ebook.payment.domain.Payment;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OrderService {

    private static final DateTimeFormatter ORDER_DATE = DateTimeFormatter.BASIC_ISO_DATE;

    private final OrdersRepository ordersRepository;
    private final PaymentRepository paymentRepository;
    private final EbookRepository ebookRepository;
    private final BookshelfRepository bookshelfRepository;
    private final CartRepository cartRepository;
    private final CouponRepository couponRepository;
    private final MemberCouponRepository memberCouponRepository;
    private final ShopMetrics metrics;
    private final Clock clock;

    // 주문 전 확인용: 판매 중이고 아직 보유하지 않은 전자책만 주문할 수 있습니다.
    public List<Ebook> orderableEbooks(Long memberId, Collection<Long> ebookIds) {
        List<Long> ids = List.copyOf(new LinkedHashSet<>(ebookIds));
        if (ids.isEmpty()) {
            throw new BusinessException(ErrorCode.EMPTY_ORDER);
        }
        Map<Long, Ebook> ebooks = ebookRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(Ebook::getId, Function.identity()));
        if (ebooks.size() != ids.size()) {
            throw new BusinessException(ErrorCode.EBOOK_NOT_FOUND);
        }
        ebooks.values().stream().filter(e -> !e.isOnSale()).findFirst().ifPresent(e -> {
            throw new BusinessException(ErrorCode.EBOOK_NOT_ON_SALE);
        });
        if (!bookshelfRepository.findByMemberIdAndEbookIdInAndActiveTrue(memberId, ids).isEmpty()) {
            throw new BusinessException(ErrorCode.ALREADY_OWNED);
        }
        return ids.stream().map(ebooks::get).toList();
    }

    // 주문서에 보여 줄 쿠폰: 회원이 가진 쿠폰 중 지금 이 금액에 쓸 수 있고 할인이 생기는 것. 할인이 큰 순서입니다.
    public List<UsableCoupon> usableCoupons(Long memberId, long orderAmount) {
        List<MemberCoupon> available = memberCouponRepository.findByMemberIdAndStatus(memberId, MemberCouponStatus.AVAILABLE);
        if (available.isEmpty()) {
            return List.of();
        }
        LocalDateTime now = LocalDateTime.now(clock);
        Map<Long, Coupon> coupons = couponRepository.findAllById(available.stream().map(MemberCoupon::getCouponId).toList())
                .stream().collect(Collectors.toMap(Coupon::getId, Function.identity()));
        return available.stream()
                .filter(memberCoupon -> coupons.containsKey(memberCoupon.getCouponId()))
                .filter(memberCoupon -> coupons.get(memberCoupon.getCouponId()).isUsableAt(now))
                .map(memberCoupon -> {
                    Coupon coupon = coupons.get(memberCoupon.getCouponId());
                    return new UsableCoupon(memberCoupon.getId(), coupon.getName(), coupon.discountFor(orderAmount));
                })
                .filter(usable -> usable.discountAmount() > 0)
                .sorted(Comparator.comparingLong(UsableCoupon::discountAmount).reversed())
                .toList();
    }

    @Transactional
    public String create(Long memberId, Collection<Long> ebookIds, PaymentMethod method) {
        return create(memberId, ebookIds, method, null);
    }

    // 주문 생성: 주문(PENDING) + 항목(가격 스냅샷) + 결제(READY)를 한 트랜잭션으로 만들고, 장바구니에서 해당 항목을 뺍니다.
    // memberCouponId가 있으면 쿠폰을 사용 처리하고 할인한 금액으로 결제를 만듭니다. 한 주문에 쿠폰은 한 장입니다.
    @Transactional
    public String create(Long memberId, Collection<Long> ebookIds, PaymentMethod method, Long memberCouponId) {
        List<Ebook> ebooks = orderableEbooks(memberId, ebookIds);
        LocalDateTime now = LocalDateTime.now(clock);
        List<Orders.Line> lines = ebooks.stream().map(e -> new Orders.Line(e.getId(), e.getTitle(), e.getSalePrice())).toList();
        long discountAmount = memberCouponId == null ? 0
                : useCoupon(memberId, memberCouponId, lines.stream().mapToLong(Orders.Line::price).sum(), now);
        String orderNo = now.format(ORDER_DATE) + "-" + "%06d".formatted(ordersRepository.nextOrderNoSequence());
        Orders order = ordersRepository.save(memberCouponId == null
                ? Orders.create(orderNo, memberId, now, lines)
                : Orders.createWithCoupon(orderNo, memberId, now, lines, memberCouponId, discountAmount));
        paymentRepository.save(Payment.ready(order.getId(), method == null ? PaymentMethod.MOCK : method,
                order.getPaidAmount()));
        cartRepository.findByMemberId(memberId).ifPresent(cart -> cart.removeEbooks(ebooks.stream().map(Ebook::getId).toList()));
        metrics.orderCreated((method == null ? PaymentMethod.MOCK : method).name(), memberCouponId != null);
        log.info("order created. orderNo={}, memberId={}, amount={}", orderNo, memberId, order.getPaidAmount());
        return orderNo;
    }

    @Transactional
    public void cancel(Long memberId, String orderNo) {
        Orders order = findOwned(memberId, orderNo);
        cancelPending(order);
    }

    // 결제하지 않고 일정 시간이 지난 주문을 취소합니다. 스케줄러가 부릅니다.
    @Transactional
    public int cancelExpiredPending(Duration timeout) {
        LocalDateTime cutoff = LocalDateTime.now(clock).minus(timeout);
        List<Orders> expired = ordersRepository.findByStatusAndOrderedAtBefore(OrderStatus.PENDING, cutoff);
        expired.forEach(this::cancelPending);
        if (!expired.isEmpty()) {
            log.info("expired pending orders canceled. count={}", expired.size());
        }
        return expired.size();
    }

    public Orders findOwned(Long memberId, String orderNo) {
        return ordersRepository.findByOrderNo(orderNo)
                .filter(order -> order.isOwnedBy(memberId))
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));
    }

    // 결제 전에 취소된 주문의 쿠폰은 다시 쓸 수 있게 되돌립니다. 결제한 뒤 환불한 주문의 쿠폰은 되돌리지 않습니다.
    private void cancelPending(Orders order) {
        LocalDateTime now = LocalDateTime.now(clock);
        order.cancel(now);
        paymentRepository.findByOrderId(order.getId()).ifPresent(payment -> payment.cancel(now));
        if (order.hasCoupon()) {
            memberCouponRepository.findById(order.getMemberCouponId()).ifPresent(MemberCoupon::restore);
        }
    }

    /**
     * 쿠폰을 사용 처리하고 할인액을 돌려줍니다.
     * 회원 쿠폰 행을 잠근 뒤(SELECT ... FOR UPDATE) 상태를 확인하므로, 같은 쿠폰으로 주문 두 건이 동시에 들어오면
     * 먼저 잠근 쪽만 쓰고 나중 쪽은 "이미 사용한 쿠폰" 오류를 받습니다.
     * 남의 쿠폰은 "없음"과 똑같이 처리합니다.
     */
    private long useCoupon(Long memberId, Long memberCouponId, long orderAmount, LocalDateTime now) {
        MemberCoupon memberCoupon = memberCouponRepository.findByIdForUpdate(memberCouponId)
                .filter(owned -> owned.isOwnedBy(memberId))
                .orElseThrow(() -> new BusinessException(ErrorCode.COUPON_NOT_FOUND));
        Coupon coupon = couponRepository.findById(memberCoupon.getCouponId())
                .orElseThrow(() -> new BusinessException(ErrorCode.COUPON_NOT_FOUND));
        if (!coupon.isUsableAt(now)) {
            throw new BusinessException(ErrorCode.COUPON_NOT_USABLE, "쿠폰 사용 기간이 아닙니다.");
        }
        long discountAmount = coupon.discountFor(orderAmount);
        if (discountAmount <= 0) {
            throw new BusinessException(ErrorCode.COUPON_NOT_USABLE,
                    "%,d원 이상 주문할 때 쓸 수 있는 쿠폰입니다.".formatted(coupon.getMinOrderAmount()));
        }
        memberCoupon.use(now);
        return discountAmount;
    }

    public record UsableCoupon(Long memberCouponId, String name, long discountAmount) {
    }
}
