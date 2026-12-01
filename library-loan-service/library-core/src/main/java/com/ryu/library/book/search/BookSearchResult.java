package com.ryu.library.book.search;

import java.util.List;

// 검색 엔진이 찾은 도서 ID(관련도 높은 순)와 전체 일치 건수. 도서 내용과 소장 현황은 DB에서 다시 읽습니다.
public record BookSearchResult(List<Long> bookIds, long totalHits) {
}
