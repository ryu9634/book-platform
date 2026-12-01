package com.ryu.ebook.admin.global.cache;

import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class CatalogCacheEvictorTest {

    private static final List<String> KEYS = List.of("ebook:cache:home-bestsellers:all", "ebook:cache:home-new-arrivals:all");

    private final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
    private final CatalogCacheEvictor evictor = new CatalogCacheEvictor(redisTemplate);

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("트랜잭션 밖에서는 메인 화면 캐시 키를 바로 지운다")
    void evict_트랜잭션밖_바로삭제() {
        // when
        evictor.evictEbookDependentCaches();

        // then
        verify(redisTemplate).delete(KEYS);
    }

    @Test
    @DisplayName("트랜잭션 안에서는 커밋된 뒤에 지우고, 롤백되면 지우지 않는다")
    void evict_트랜잭션안_커밋후삭제() {
        // given: 트랜잭션이 진행 중
        TransactionSynchronizationManager.initSynchronization();

        // when
        evictor.evictEbookDependentCaches();

        // then: 아직 지우지 않았다
        verify(redisTemplate, never()).delete(anyCollection());

        // 롤백으로 끝나면 afterCommit이 불리지 않아 그대로 남고, 커밋되면 지운다
        List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
        synchronizations.forEach(s -> s.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
        verify(redisTemplate, never()).delete(anyCollection());
        synchronizations.forEach(TransactionSynchronization::afterCommit);
        verify(redisTemplate).delete(KEYS);
    }

    @Test
    @DisplayName("Redis 오류로 캐시를 지우지 못해도 예외를 던지지 않는다")
    void evict_Redis오류_예외없음() {
        // given
        willThrow(new QueryTimeoutException("timeout")).given(redisTemplate).delete(anyCollection());

        // when, then: 예외가 나오지 않는다
        evictor.evictEbookDependentCaches();
    }
}
