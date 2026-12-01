package com.ryu.ebook.user.global.config;

import com.ryu.ebook.global.cache.CatalogCacheNames;
import com.ryu.ebook.user.ebook.dto.CategoryOption;
import com.ryu.ebook.user.ebook.dto.EbookSummaryResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.json.JsonMapper;

/**
 * Redis 캐시 설정. 캐시마다 유효 시간과 값의 타입을 정합니다.
 * - 값은 JSON으로 저장합니다. redis-cli로 내용을 읽을 수 있고, 클래스를 다시 빌드해도 깨지지 않습니다.
 * - 타입 정보를 JSON에 넣는 방식(Generic 직렬화)은 쓰지 않습니다. record는 final이라 타입 정보가 붙지 않아
 *   읽을 때 Map으로 돌아오기 때문입니다. 대신 캐시마다 값의 타입을 직렬화기에 직접 알려 줍니다.
 */
@Slf4j
@Configuration
@EnableCaching
public class CacheConfig implements CachingConfigurer {

    static final Duration HOME_TTL = Duration.ofMinutes(1);
    static final Duration CATEGORIES_TTL = Duration.ofMinutes(10);

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Bean
    public RedisCacheManager cacheManager(RedisConnectionFactory connectionFactory) {
        return RedisCacheManager.builder(connectionFactory)
                .withInitialCacheConfigurations(cacheConfigurations())
                // 여기 정의하지 않은 이름으로 캐시가 만들어지지 않게 합니다. 오타로 유효 시간 없는 캐시가 생기는 일을 막습니다.
                .disableCreateOnMissingCache()
                .build();
    }

    static Map<String, RedisCacheConfiguration> cacheConfigurations() {
        JavaType ebookList = JSON.getTypeFactory().constructCollectionType(List.class, EbookSummaryResponse.class);
        JavaType categoryList = JSON.getTypeFactory().constructCollectionType(List.class, CategoryOption.class);
        return Map.of(
                // 메인 화면 목록: 판매 수가 바뀌어도 순위가 1분 늦게 반영되는 것은 괜찮습니다.
                // 등록, 가격, 판매 상태 변경은 관리자 앱이 바로 지웁니다.
                CatalogCacheNames.HOME_BESTSELLERS, configuration(CatalogCacheNames.HOME_BESTSELLERS, HOME_TTL, ebookList),
                CatalogCacheNames.HOME_NEW_ARRIVALS, configuration(CatalogCacheNames.HOME_NEW_ARRIVALS, HOME_TTL, ebookList),
                // 분류는 마이그레이션으로만 바뀝니다. 지우는 곳이 없어 유효 시간으로만 갱신합니다.
                CatalogCacheNames.CATEGORIES, configuration(CatalogCacheNames.CATEGORIES, CATEGORIES_TTL, categoryList));
    }

    private static RedisCacheConfiguration configuration(String cacheName, Duration ttl, JavaType valueType) {
        return RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(ttl)
                .computePrefixWith(name -> CatalogCacheNames.prefixOf(cacheName))
                .serializeValuesWith(SerializationPair.fromSerializer(new JacksonJsonRedisSerializer<>(JSON, valueType)));
    }

    // 캐시는 없어도 되는 것이라, Redis 오류로 조회가 실패하면 로그만 남기고 원래 조회(DB)로 넘어갑니다.
    @Override
    public CacheErrorHandler errorHandler() {
        return new CacheErrorHandler() {
            @Override
            public void handleCacheGetError(RuntimeException exception, Cache cache, Object key) {
                log.warn("cache get failed. cache={}, cause={}", cache.getName(), exception.getClass().getSimpleName());
            }

            @Override
            public void handleCachePutError(RuntimeException exception, Cache cache, Object key, Object value) {
                log.warn("cache put failed. cache={}, cause={}", cache.getName(), exception.getClass().getSimpleName());
            }

            @Override
            public void handleCacheEvictError(RuntimeException exception, Cache cache, Object key) {
                log.warn("cache evict failed. cache={}, cause={}", cache.getName(), exception.getClass().getSimpleName());
            }

            @Override
            public void handleCacheClearError(RuntimeException exception, Cache cache) {
                log.warn("cache clear failed. cache={}, cause={}", cache.getName(), exception.getClass().getSimpleName());
            }
        };
    }
}
