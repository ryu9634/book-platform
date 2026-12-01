package com.ryu.library.book.search;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 도서 검색 엔진 설정.
 *
 * @param enabled false면 검색 엔진을 쓰지 않고 DB 검색만 합니다(색인도 하지 않음).
 * @param index   색인 이름. ebook 서비스와 같은 Elasticsearch를 쓰므로 이름으로 나눕니다.
 */
@ConfigurationProperties(prefix = "library.search")
public record BookSearchProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("library-book") String index) {
}
