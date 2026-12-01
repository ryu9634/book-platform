package com.ryu.ebook.order.repository;

import static com.ryu.ebook.member.domain.QMember.member;
import static com.ryu.ebook.order.domain.QOrders.orders;

import com.querydsl.core.types.Order;
import com.querydsl.core.types.OrderSpecifier;
import com.querydsl.core.types.Projections;
import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.core.types.dsl.ComparableExpressionBase;
import com.querydsl.jpa.impl.JPAQueryFactory;
import com.ryu.ebook.order.domain.OrderStatus;
import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.support.PageableExecutionUtils;

// 이름이 "{Repository 인터페이스}Impl"이어야 Spring Data가 OrdersRepository의 구현으로 연결합니다.
public class OrdersRepositoryImpl implements OrdersRepositoryCustom {

    // 정렬 기준은 요청 파라미터로 들어오므로 허용한 속성만 받습니다. 그 밖의 이름은 무시합니다.
    private static final Map<String, ComparableExpressionBase<?>> SORTABLE = Map.of(
            "orderedAt", orders.orderedAt,
            "paidAt", orders.paidAt,
            "paidAmount", orders.paidAmount);

    private final JPAQueryFactory queryFactory;

    // JPAQueryFactory를 빈으로 두지 않고 여기서 만듭니다. 빈으로 두면 Repository만 띄우는 @DataJpaTest마다
    // 설정 클래스를 따로 가져와야 합니다. 주입되는 EntityManager는 현재 트랜잭션의 것으로 연결해 주는 프록시입니다.
    public OrdersRepositoryImpl(EntityManager entityManager) {
        this.queryFactory = new JPAQueryFactory(entityManager);
    }

    @Override
    public Page<AdminOrderView> searchForAdmin(AdminOrderSearch search, Pageable pageable) {
        BooleanExpression[] conditions = {
                statusEq(search.status()),
                orders.orderedAt.goe(search.from()),
                orders.orderedAt.lt(search.to()),
                keywordMatches(search.keyword())};

        List<AdminOrderView> content = queryFactory
                .select(Projections.constructor(AdminOrderView.class, orders.orderNo, member.id, member.loginId,
                        member.name, orders.status, orders.paidAmount, orders.orderedAt, orders.paidAt))
                .from(orders)
                // 주문은 회원을 ID로만 참조하므로(다른 애그리거트) 연관관계 없이 ID로 조인합니다.
                .join(member).on(member.id.eq(orders.memberId))
                .where(conditions)
                .orderBy(orderSpecifiers(pageable.getSort()))
                .offset(pageable.getOffset())
                .limit(pageable.getPageSize())
                .fetch();

        // 마지막 페이지처럼 건수를 계산으로 알 수 있으면 count 쿼리를 보내지 않습니다.
        return PageableExecutionUtils.getPage(content, pageable, () -> {
            Long total = queryFactory.select(orders.count())
                    .from(orders)
                    .join(member).on(member.id.eq(orders.memberId))
                    .where(conditions)
                    .fetchOne();
            return total == null ? 0 : total;
        });
    }

    // null을 돌려주면 where()가 그 조건을 건너뜁니다. 조건마다 메서드를 나눠 두는 이유입니다.
    private BooleanExpression statusEq(OrderStatus status) {
        return status == null ? null : orders.status.eq(status);
    }

    // 주문번호는 정확히 일치, 회원 아이디와 이름은 부분 일치.
    private BooleanExpression keywordMatches(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return null;
        }
        return orders.orderNo.eq(keyword)
                .or(member.loginId.contains(keyword))
                .or(member.name.contains(keyword));
    }

    private OrderSpecifier<?>[] orderSpecifiers(Sort sort) {
        List<OrderSpecifier<?>> specifiers = new ArrayList<>();
        for (Sort.Order order : sort) {
            ComparableExpressionBase<?> path = SORTABLE.get(order.getProperty());
            if (path != null) {
                specifiers.add(new OrderSpecifier<>(order.isAscending() ? Order.ASC : Order.DESC, path));
            }
        }
        if (specifiers.isEmpty()) {
            specifiers.add(orders.orderedAt.desc());
        }
        // 같은 시각의 주문이 페이지마다 다른 순서로 나오지 않도록 ID로 순서를 고정합니다.
        specifiers.add(orders.id.desc());
        return specifiers.toArray(OrderSpecifier[]::new);
    }
}
