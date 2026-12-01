package com.ryu.ebook.ebook.search;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 전자책 검색 엔진 설정.
 *
 * @param enabled    false면 검색 엔진을 쓰지 않고 DB 검색만 합니다(색인도 하지 않음).
 * @param index      색인 이름
 * @param maxMatches 정렬을 DB에 맡길 때 검색 엔진에서 가져올 ID 수의 상한. Oracle IN 목록의 한도(1000)를 넘지 않게 합니다.
 */
@ConfigurationProperties(prefix = "ebook.search")
public record EbookSearchProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("ebook") String index,
        @DefaultValue("1000") int maxMatches) {

    public EbookSearchProperties {
        if (maxMatches < 1 || maxMatches > 1000) {
            throw new IllegalArgumentException("ebook.search.max-matches는 1~1000이어야 합니다.");
        }
    }
}
