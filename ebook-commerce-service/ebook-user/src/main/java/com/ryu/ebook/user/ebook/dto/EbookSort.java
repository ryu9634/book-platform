package com.ryu.ebook.user.ebook.dto;

import org.springframework.data.domain.Sort;

// 목록 정렬. 화면에서 받은 값을 정해진 정렬로만 바꿔 임의의 컬럼으로 정렬하지 못하게 합니다.
public enum EbookSort {
    // 검색어와 잘 맞는 순. 검색 엔진이 정한 순서를 그대로 씁니다. 검색어가 없으면 의미가 없어 인기순으로 바꿉니다.
    RELEVANCE(Sort.unsorted()),
    POPULAR(Sort.by(Sort.Order.desc("salesCount"), Sort.Order.desc("id"))),
    NEWEST(Sort.by(Sort.Order.desc("id"))),
    PRICE_ASC(Sort.by(Sort.Order.asc("salePrice"), Sort.Order.desc("id"))),
    PRICE_DESC(Sort.by(Sort.Order.desc("salePrice"), Sort.Order.desc("id")));

    private final Sort sort;

    EbookSort(Sort sort) {
        this.sort = sort;
    }

    public Sort sort() {
        return sort;
    }

    // 정렬을 고르지 않았으면 검색어가 있을 때는 관련도순, 없을 때는 인기순입니다.
    public static EbookSort orDefault(EbookSort sort, String keyword) {
        boolean hasKeyword = keyword != null && !keyword.isBlank();
        if (sort == null) {
            return hasKeyword ? RELEVANCE : POPULAR;
        }
        return sort == RELEVANCE && !hasKeyword ? POPULAR : sort;
    }
}
