package com.ryu.ebook.user.home.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ryu.ebook.ebook.EbookFixture;
import com.ryu.ebook.ebook.repository.EbookRepository;
import com.ryu.ebook.global.cache.CatalogCacheNames;
import com.ryu.ebook.support.RedisTestcontainersConfiguration;
import com.ryu.ebook.support.TestcontainersConfiguration;
import com.ryu.ebook.user.ebook.dto.EbookSummaryResponse;
import com.ryu.ebook.user.ebook.service.CategoryCacheService;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

// 메인 화면 목록과 분류가 실제 Redis에 캐시되는지, 키를 지우면 DB에서 다시 읽는지 확인합니다.
@Import({TestcontainersConfiguration.class, RedisTestcontainersConfiguration.class})
@ActiveProfiles("test")
@SpringBootTest
class HomeCatalogCacheTest {

    private static final String BESTSELLERS_KEY = "ebook:cache:home-bestsellers:all";

    @Autowired HomeCatalogService homeCatalogService;
    @Autowired CategoryCacheService categoryCacheService;
    @Autowired EbookRepository ebookRepository;
    @Autowired StringRedisTemplate redisTemplate;
    @Autowired JdbcTemplate jdbcTemplate;

    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("DELETE FROM EBOOK");
        Set<String> keys = redisTemplate.keys("ebook:cache:*");
        if (keys != null && !keys.isEmpty()) {
            redisTemplate.delete(keys);
        }
    }

    @Test
    @DisplayName("베스트셀러는 처음 조회할 때 Redis에 JSON으로 저장되고, 유효 시간 안에는 DB가 바뀌어도 캐시된 목록을 돌려준다")
    void bestsellers_캐시저장_캐시적중() {
        // given
        ebookRepository.save(EbookFixture.ebook("9780000000501", "캐시 전 책", 10000, 9000));

        // when: 첫 조회 뒤에 책이 하나 더 등록된다
        assertThat(homeCatalogService.bestsellers()).extracting(EbookSummaryResponse::title).containsExactly("캐시 전 책");
        ebookRepository.save(EbookFixture.ebook("9780000000502", "캐시 후 책", 10000, 9000));

        // then: 캐시된 목록 그대로이고, 값은 JSON이며 유효 시간이 60초 이하로 걸려 있다
        assertThat(homeCatalogService.bestsellers()).extracting(EbookSummaryResponse::title).containsExactly("캐시 전 책");
        assertThat(redisTemplate.opsForValue().get(BESTSELLERS_KEY)).startsWith("[{").contains("캐시 전 책");
        assertThat(redisTemplate.getExpire(BESTSELLERS_KEY, TimeUnit.SECONDS)).isBetween(1L, 60L);
    }

    @Test
    @DisplayName("관리자 앱이 지우는 키를 지우면 다음 조회는 DB에서 다시 읽는다")
    void bestsellers_키삭제_다시조회() {
        // given
        ebookRepository.save(EbookFixture.ebook("9780000000503", "캐시 전 책", 10000, 9000));
        homeCatalogService.bestsellers();
        ebookRepository.save(EbookFixture.ebook("9780000000504", "캐시 후 책", 10000, 9000));

        // when: 관리자 앱의 CatalogCacheEvictor가 하는 일
        redisTemplate.delete(CatalogCacheNames.ebookDependentRedisKeys());

        // then
        assertThat(homeCatalogService.bestsellers()).extracting(EbookSummaryResponse::title)
                .containsExactlyInAnyOrder("캐시 전 책", "캐시 후 책");
    }

    @Test
    @DisplayName("분류 목록도 캐시되고, 캐시에서 읽은 값이 원래 타입으로 돌아온다")
    void categories_캐시() {
        // when
        var first = categoryCacheService.options();
        var second = categoryCacheService.options();

        // then
        assertThat(first).isNotEmpty();
        assertThat(second).isEqualTo(first);
        assertThat(redisTemplate.hasKey("ebook:cache:categories:all")).isTrue();
    }
}
