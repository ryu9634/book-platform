package com.ryu.ebook.review.repository;

import com.ryu.ebook.global.common.TimeIdCursor;
import java.util.List;

public interface ReviewRepositoryCustom {

    // 최신순 리뷰를 cursor 다음 행부터 limit건 돌려줍니다. cursor가 null이면 처음부터입니다.
    List<ReviewView> findViewsByEbookAfter(Long ebookId, TimeIdCursor cursor, int limit);
}
