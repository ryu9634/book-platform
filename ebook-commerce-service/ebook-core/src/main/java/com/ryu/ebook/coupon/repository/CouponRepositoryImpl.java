package com.ryu.ebook.coupon.repository;

import static com.ryu.ebook.coupon.domain.QCoupon.coupon;
import static com.ryu.ebook.coupon.domain.QMemberCoupon.memberCoupon;

import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.jpa.JPAExpressions;
import com.querydsl.jpa.impl.JPAQueryFactory;
import com.ryu.ebook.coupon.domain.Coupon;
import com.ryu.ebook.coupon.domain.CouponStatus;
import jakarta.persistence.EntityManager;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;

public class CouponRepositoryImpl implements CouponRepositoryCustom {

    private final JPAQueryFactory queryFactory;

    public CouponRepositoryImpl(EntityManager entityManager) {
        this.queryFactory = new JPAQueryFactory(entityManager);
    }

    @Override
    public Page<Coupon> searchForAdmin(Boolean active, String keyword, LocalDateTime now, Pageable pageable) {
        BooleanExpression[] conditions = {activeEq(active, now), nameContains(keyword)};
        List<Coupon> content = queryFactory.selectFrom(coupon)
                .where(conditions)
                .orderBy(coupon.id.desc())
                .offset(pageable.getOffset())
                .limit(pageable.getPageSize())
                .fetch();
        return PageableExecutionUtils.getPage(content, pageable, () -> {
            Long total = queryFactory.select(coupon.count()).from(coupon).where(conditions).fetchOne();
            return total == null ? 0 : total;
        });
    }

    @Override
    public List<Coupon> findIssuableFor(Long memberId, LocalDateTime now) {
        return queryFactory.selectFrom(coupon)
                .where(issuable(now),
                        JPAExpressions.selectOne().from(memberCoupon)
                                .where(memberCoupon.couponId.eq(coupon.id), memberCoupon.memberId.eq(memberId))
                                .notExists())
                .orderBy(coupon.validTo.asc(), coupon.id.asc())
                .fetch();
    }

    private BooleanExpression activeEq(Boolean active, LocalDateTime now) {
        if (active == null) {
            return null;
        }
        return active ? issuable(now) : issuable(now).not();
    }

    // Coupon.isIssuableAt과 같은 조건입니다.
    private BooleanExpression issuable(LocalDateTime now) {
        return coupon.status.eq(CouponStatus.ACTIVE)
                .and(coupon.validFrom.loe(now))
                .and(coupon.validTo.gt(now))
                .and(coupon.issueLimit.isNull().or(coupon.issuedCount.lt(coupon.issueLimit)));
    }

    private BooleanExpression nameContains(String keyword) {
        return keyword == null || keyword.isBlank() ? null : coupon.name.contains(keyword);
    }
}
