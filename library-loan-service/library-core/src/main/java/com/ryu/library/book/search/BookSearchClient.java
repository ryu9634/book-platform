package com.ryu.library.book.search;

import com.ryu.library.book.domain.Book;
import java.util.Collection;

/**
 * 검색 엔진 연동 지점. 서비스는 이 인터페이스만 알고, 구현(Elasticsearch)은 바꿀 수 있습니다.
 * 테스트에서는 실제 검색 엔진 없이 대역으로 바꿉니다.
 * 모든 메서드는 검색 엔진을 쓸 수 없으면 SearchUnavailableException을 던집니다.
 */
public interface BookSearchClient {

    // 검색어와 잘 맞는 순으로 from번째부터 size건의 ID를 돌려줍니다. categoryId가 null이면 모든 분류에서 찾습니다.
    BookSearchResult search(String keyword, Long categoryId, int from, int size);

    // 같은 ID의 문서가 있으면 덮어씁니다.
    void index(Collection<Book> books);

    // 색인이 없으면 설정(분석기, 매핑)과 함께 만듭니다. 새로 만들었으면 true.
    boolean createIndexIfMissing();

    // 색인을 지우고 다시 만듭니다. 분석기나 매핑을 바꿨을 때 전체 재색인 전에 부릅니다.
    void recreateIndex();
}
