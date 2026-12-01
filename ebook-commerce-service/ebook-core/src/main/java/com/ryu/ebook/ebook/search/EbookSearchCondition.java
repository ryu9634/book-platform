package com.ryu.ebook.ebook.search;

import com.ryu.ebook.ebook.domain.EbookStatus;
import java.util.Set;

/**
 * 검색 엔진에 넘기는 조건.
 *
 * @param keyword            검색어(비어 있지 않음)
 * @param categoryId         null이면 모든 분류
 * @param statuses           이 상태의 전자책만
 * @param includeDescription 소개 글까지 검색할지. 목록 검색은 제목·저자·출판사만, 챗봇 후보 검색은 소개 글까지 봅니다.
 * @param matchAllTerms      true면 검색어의 모든 낱말이 들어 있어야 하고, false면 하나만 맞아도 됩니다(많이 맞을수록 위).
 */
public record EbookSearchCondition(String keyword, Long categoryId, Set<EbookStatus> statuses,
        boolean includeDescription, boolean matchAllTerms) {
}
