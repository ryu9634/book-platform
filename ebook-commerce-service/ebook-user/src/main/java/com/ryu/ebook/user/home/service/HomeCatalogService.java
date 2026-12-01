package com.ryu.ebook.user.home.service;

import com.ryu.ebook.global.cache.CatalogCacheNames;
import com.ryu.ebook.user.ebook.dto.EbookSummaryResponse;
import com.ryu.ebook.user.ebook.service.EbookQueryService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

/**
 * 메인 화면의 베스트셀러와 신간 목록. 모든 방문자가 같은 결과를 보고 가장 자주 열리는 화면이라 Redis에 캐시합니다(cache-aside).
 * 캐시에 있으면 그대로 돌려주고, 없으면 DB에서 읽어 캐시에 넣습니다.
 * 관리자 앱이 전자책을 등록하거나 가격, 판매 상태를 바꾸면 이 캐시를 지웁니다(CatalogCacheEvictor).
 */
@Service
@RequiredArgsConstructor
public class HomeCatalogService {

    private final EbookQueryService ebookQueryService;

    @Cacheable(cacheNames = CatalogCacheNames.HOME_BESTSELLERS, key = CatalogCacheNames.KEY_EXPRESSION)
    public List<EbookSummaryResponse> bestsellers() {
        return ebookQueryService.bestsellers();
    }

    @Cacheable(cacheNames = CatalogCacheNames.HOME_NEW_ARRIVALS, key = CatalogCacheNames.KEY_EXPRESSION)
    public List<EbookSummaryResponse> newArrivals() {
        return ebookQueryService.newArrivals();
    }
}
