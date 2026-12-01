package com.ryu.ebook.review.repository;

import static com.ryu.ebook.member.domain.QMember.member;
import static com.ryu.ebook.review.domain.QReview.review;

import com.querydsl.core.types.Projections;
import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.jpa.impl.JPAQueryFactory;
import com.ryu.ebook.global.common.TimeIdCursor;
import jakarta.persistence.EntityManager;
import java.util.List;

public class ReviewRepositoryImpl implements ReviewRepositoryCustom {

    private final JPAQueryFactory queryFactory;

    public ReviewRepositoryImpl(EntityManager entityManager) {
        this.queryFactory = new JPAQueryFactory(entityManager);
    }

    // OFFSET은 건너뛸 행을 모두 읽고 버리지만, 커서 조건은 인덱스에서 그 위치를 바로 찾아 limit건만 읽습니다.
    // 정렬과 인덱스(EBOOK_ID, CREATED_AT DESC, REVIEW_ID DESC)의 순서가 같아 정렬 작업도 생기지 않습니다.
    @Override
    public List<ReviewView> findViewsByEbookAfter(Long ebookId, TimeIdCursor cursor, int limit) {
        return queryFactory
                .select(Projections.constructor(ReviewView.class, review.id, member.id, member.name, review.rating,
                        review.content, review.createdAt, review.updatedAt))
                .from(review)
                .join(member).on(member.id.eq(review.memberId))
                .where(review.ebookId.eq(ebookId), after(cursor))
                .orderBy(review.createdAt.desc(), review.id.desc())
                .limit(limit)
                .fetch();
    }

    // (createdAt, id) < (커서 시각, 커서 ID). 행 값 비교 대신 OR로 풀어 써서 DB에 상관없이 같은 의미가 되게 합니다.
    private BooleanExpression after(TimeIdCursor cursor) {
        if (cursor == null) {
            return null;
        }
        return review.createdAt.lt(cursor.time())
                .or(review.createdAt.eq(cursor.time()).and(review.id.lt(cursor.id())));
    }
}
