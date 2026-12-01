package com.ryu.ebook.admin.event;

import com.ryu.ebook.outbox.domain.OutboxStatus;
import com.ryu.ebook.outbox.repository.OutboxEventRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * 발행을 마친 아웃박스 이벤트를 정리합니다. 지우지 않으면 전자책을 바꿀 때마다 행이 끝없이 쌓입니다.
 *
 * - 발행 완료(PUBLISHED)이고 보존 기간이 지난 것만 지웁니다. 발행 대기(PENDING)는 오래됐어도 지우지 않습니다. 아직 보내야 할 이벤트입니다.
 * - 바로 지우지 않고 며칠 남겨 두는 것은 "이 이벤트를 정말 보냈나"를 확인할 수 있게 하려는 것입니다.
 */
@Slf4j
@RequiredArgsConstructor
public class OutboxCleaner {

    private final OutboxEventRepository outboxEventRepository;
    private final EbookEventProperties properties;
    private final Clock clock;

    @Scheduled(cron = "${ebook.event.outbox-cleanup-cron:0 30 3 * * *}", zone = "Asia/Seoul")
    public void deleteExpiredOnSchedule() {
        int deleted = deletePublishedBefore(LocalDateTime.now(clock).minus(properties.outboxRetention()));
        log.info("outbox cleaned. deleted={}", deleted);
    }

    // 이 시각보다 먼저 발행을 마친 이벤트를 지우고, 지운 수를 돌려줍니다.
    public int deletePublishedBefore(LocalDateTime before) {
        return outboxEventRepository.deleteByStatusAndPublishedAtBefore(OutboxStatus.PUBLISHED, before);
    }
}
