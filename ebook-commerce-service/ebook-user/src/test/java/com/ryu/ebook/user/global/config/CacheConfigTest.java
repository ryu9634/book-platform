package com.ryu.ebook.user.global.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.ryu.ebook.global.cache.CatalogCacheNames;
import com.ryu.ebook.user.ebook.dto.CategoryOption;
import com.ryu.ebook.user.ebook.dto.EbookSummaryResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.cache.RedisCacheConfiguration;

// Redis 없이 캐시 설정만 확인합니다: 값이 JSON으로 저장되고 원래 타입으로 돌아오는지, 키와 유효 시간이 맞는지.
class CacheConfigTest {

    private final Map<String, RedisCacheConfiguration> configurations = CacheConfig.cacheConfigurations();

    @Test
    @DisplayName("전자책 목록은 JSON으로 저장되고, 읽으면 Map이 아니라 원래 record 목록으로 돌아온다")
    void 전자책목록_JSON_왕복() {
        // given
        List<EbookSummaryResponse> ebooks = List.of(
                new EbookSummaryResponse(1L, "이펙티브 자바", "조슈아 블로크", null, 36000, 32400, 10, "컴퓨터/IT", true));
        var pair = configurations.get(CatalogCacheNames.HOME_BESTSELLERS).getValueSerializationPair();

        // when
        ByteBuffer written = pair.write(ebooks);
        String json = StandardCharsets.UTF_8.decode(written.duplicate()).toString();
        Object read = pair.read(written);

        // then
        assertThat(json).startsWith("[{").contains("\"title\":\"이펙티브 자바\"").doesNotContain("@class");
        assertThat(read).isEqualTo(ebooks);
    }

    @Test
    @DisplayName("분류 목록과 빈 목록도 원래 타입으로 돌아온다")
    void 분류목록_빈목록_왕복() {
        // given
        List<CategoryOption> categories = List.of(new CategoryOption(1L, "소설"), new CategoryOption(2L, "컴퓨터/IT"));
        var categoryPair = configurations.get(CatalogCacheNames.CATEGORIES).getValueSerializationPair();
        var ebookPair = configurations.get(CatalogCacheNames.HOME_NEW_ARRIVALS).getValueSerializationPair();

        // when, then
        assertThat(categoryPair.read(categoryPair.write(categories))).isEqualTo(categories);
        assertThat(ebookPair.read(ebookPair.write(List.of()))).isEqualTo(List.of());
    }

    @Test
    @DisplayName("캐시마다 유효 시간이 있고, Redis 키는 관리자 앱이 지우는 키와 같다")
    void 유효시간_키() {
        // when, then
        assertThat(configurations).containsOnlyKeys(CatalogCacheNames.HOME_BESTSELLERS,
                CatalogCacheNames.HOME_NEW_ARRIVALS, CatalogCacheNames.CATEGORIES);
        assertThat(configurations.get(CatalogCacheNames.HOME_BESTSELLERS).getTtlFunction()
                .getTimeToLive(CatalogCacheNames.KEY, List.of())).isEqualTo(Duration.ofMinutes(1));
        assertThat(configurations.get(CatalogCacheNames.CATEGORIES).getTtlFunction()
                .getTimeToLive(CatalogCacheNames.KEY, List.of())).isEqualTo(Duration.ofMinutes(10));
        assertThat(configurations.get(CatalogCacheNames.HOME_BESTSELLERS).getKeyPrefixFor(CatalogCacheNames.HOME_BESTSELLERS)
                + CatalogCacheNames.KEY).isEqualTo("ebook:cache:home-bestsellers:all");
        assertThat(CatalogCacheNames.ebookDependentRedisKeys())
                .containsExactly("ebook:cache:home-bestsellers:all", "ebook:cache:home-new-arrivals:all");
    }
}
