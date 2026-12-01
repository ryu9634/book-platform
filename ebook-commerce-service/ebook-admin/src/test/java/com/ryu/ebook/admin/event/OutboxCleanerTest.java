package com.ryu.ebook.admin.event;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.ryu.ebook.outbox.domain.OutboxStatus;
import com.ryu.ebook.outbox.repository.OutboxEventRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class OutboxCleanerTest {

    private final OutboxEventRepository repository = mock(OutboxEventRepository.class);
    private final OutboxCleaner cleaner = new OutboxCleaner(repository,
            new EbookEventProperties(true, 100, Duration.ofSeconds(1), Duration.ofSeconds(1), 3, Duration.ofDays(7)),
            Clock.fixed(Instant.parse("2026-12-01T18:30:00Z"), ZoneId.of("Asia/Seoul")));

    @Test
    @DisplayName("정기 정리는 지금보다 보존 기간만큼 앞선 시각 이전에 발행을 마친 이벤트만 지운다")
    void deleteExpiredOnSchedule_보존기간이전_발행완료만() {
        // when: 서울 시각 12월 2일 03:30
        cleaner.deleteExpiredOnSchedule();

        // then: 7일 전
        verify(repository).deleteByStatusAndPublishedAtBefore(OutboxStatus.PUBLISHED, LocalDateTime.of(2026, 11, 25, 3, 30));
    }
}
