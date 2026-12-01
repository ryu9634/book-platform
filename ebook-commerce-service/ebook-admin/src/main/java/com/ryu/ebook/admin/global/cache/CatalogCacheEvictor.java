package com.ryu.ebook.admin.global.cache;

import com.ryu.ebook.global.cache.CatalogCacheNames;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 관리자 앱이 전자책을 바꾼 뒤, 회원 앱이 Redis에 둔 메인 화면 캐시를 지웁니다.
 * 캐시가 메모리가 아니라 Redis에 있어서 다른 앱(관리자)이 지울 수 있습니다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CatalogCacheEvictor {

    private final StringRedisTemplate redisTemplate;

    /**
     * 트랜잭션 안에서 부르면 커밋된 뒤에 지웁니다.
     * 커밋 전에 지우면, 그 사이에 들어온 조회가 바뀌기 전 데이터를 읽어 캐시에 다시 넣을 수 있습니다.
     * 롤백되면 지우지 않습니다.
     */
    public void evictEbookDependentCaches() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    evictNow();
                }
            });
            return;
        }
        evictNow();
    }

    // 캐시를 못 지워도 관리자 작업은 이미 커밋됐습니다. 실패하면 로그만 남기고, 캐시는 유효 시간이 지나면 스스로 갱신됩니다.
    private void evictNow() {
        try {
            redisTemplate.delete(CatalogCacheNames.ebookDependentRedisKeys());
        } catch (RuntimeException e) {
            log.warn("catalog cache evict failed. cause={}", e.getClass().getSimpleName());
        }
    }
}
