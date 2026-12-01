package com.ryu.ebook.ebook.search;

import java.util.List;

// 검색 엔진이 찾은 전자책 ID(관련도 높은 순)와 전체 일치 건수. 전자책 내용은 DB에서 다시 읽습니다.
public record EbookSearchResult(List<Long> ebookIds, long totalHits) {
}
