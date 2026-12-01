package com.ryu.ebook.global.cache;

import java.util.List;

/**
 * 회원 앱이 Redis에 두는 카탈로그 캐시의 이름. 회원 앱이 읽고 채우며, 관리자 앱이 전자책을 바꾼 뒤 지웁니다.
 * 두 앱이 같은 키를 가리켜야 하므로 이름과 키 규칙을 core에 둡니다.
 */
public final class CatalogCacheNames {

    public static final String HOME_BESTSELLERS = "home-bestsellers";
    public static final String HOME_NEW_ARRIVALS = "home-new-arrivals";
    public static final String CATEGORIES = "categories";

    // 인자가 없는 조회라 캐시마다 항목이 하나뿐입니다. 키를 고정해 두어야 다른 앱에서도 같은 키를 지울 수 있습니다.
    public static final String KEY = "all";
    public static final String KEY_EXPRESSION = "'" + KEY + "'";

    private static final String PREFIX = "ebook:cache:";

    private CatalogCacheNames() {
    }

    // 캐시 이름에 붙는 Redis 키 앞부분. 예: ebook:cache:home-bestsellers:
    public static String prefixOf(String cacheName) {
        return PREFIX + cacheName + ":";
    }

    public static String redisKeyOf(String cacheName) {
        return prefixOf(cacheName) + KEY;
    }

    // 전자책이 등록되거나 가격, 판매 상태가 바뀌면 달라지는 캐시
    public static List<String> ebookDependentRedisKeys() {
        return List.of(redisKeyOf(HOME_BESTSELLERS), redisKeyOf(HOME_NEW_ARRIVALS));
    }
}
