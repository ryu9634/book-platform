package com.ryu.ebook.outbox.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class OutboxEventTest {

    @Test
    @DisplayName("새 이벤트는 발행 대기 상태이고 이벤트마다 다른 고유 ID를 가진다")
    void pending_고유ID() {
        // when
        OutboxEvent first = OutboxEvent.pending("ebook-event", 10L, "EBOOK_CHANGED", "{}");
        OutboxEvent second = OutboxEvent.pending("ebook-event", 10L, "EBOOK_CHANGED", "{}");

        // then
        assertThat(first.isPending()).isTrue();
        assertThat(first.getAttemptCount()).isZero();
        assertThat(first.getEventKey()).hasSize(36).isNotEqualTo(second.getEventKey());
    }

    @Test
    @DisplayName("보내지 못하면 대기로 남기고 시도 횟수와 오류를 적으며, 긴 오류는 컬럼 길이에 맞춰 자른다")
    void recordFailure_대기유지() {
        // given
        OutboxEvent event = OutboxEvent.pending("ebook-event", 10L, "EBOOK_CHANGED", "{}");

        // when
        event.recordFailure("TimeoutException");
        event.recordFailure("x".repeat(600));

        // then
        assertThat(event.isPending()).isTrue();
        assertThat(event.getAttemptCount()).isEqualTo(2);
        assertThat(event.getLastError()).hasSize(500);
    }

    @Test
    @DisplayName("발행에 성공하면 발행 시각을 적고 이전 오류를 지운다")
    void markPublished_완료() {
        // given
        OutboxEvent event = OutboxEvent.pending("ebook-event", 10L, "EBOOK_CHANGED", "{}");
        event.recordFailure("TimeoutException");
        LocalDateTime now = LocalDateTime.of(2026, 12, 1, 10, 0);

        // when
        event.markPublished(now);

        // then
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        assertThat(event.getPublishedAt()).isEqualTo(now);
        assertThat(event.getLastError()).isNull();
        assertThat(event.getAttemptCount()).isEqualTo(2);
    }
}
