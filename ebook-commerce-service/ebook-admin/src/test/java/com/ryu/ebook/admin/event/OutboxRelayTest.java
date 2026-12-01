package com.ryu.ebook.admin.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.ryu.ebook.outbox.domain.OutboxEvent;
import com.ryu.ebook.outbox.domain.OutboxStatus;
import com.ryu.ebook.outbox.repository.OutboxEventRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.common.errors.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.data.domain.Pageable;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class OutboxRelayTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    private static final Instant NOW = Instant.parse("2026-12-01T01:00:00Z");

    private final OutboxEventRepository repository = mock(OutboxEventRepository.class);
    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
    private final OutboxRelay relay = new OutboxRelay(repository, kafkaTemplate,
            new TransactionTemplate(mock(PlatformTransactionManager.class)),
            new EbookEventProperties(true, 100, Duration.ofSeconds(1), Duration.ofSeconds(1), 3, Duration.ofDays(7)), Clock.fixed(NOW, ZONE));

    private OutboxEvent first;
    private OutboxEvent second;
    private OutboxEvent third;

    @BeforeEach
    void setUp() {
        first = event(1L, 10L);
        second = event(2L, 11L);
        third = event(3L, 10L);
        given(repository.findByStatusOrderByIdAsc(any(OutboxStatus.class), any(Pageable.class)))
                .willReturn(List.of(first, second, third));
    }

    @Test
    @DisplayName("저장된 순서대로 보내고, Kafka가 받았다고 답한 이벤트만 발행 완료로 표시한다")
    void publishPending_순서대로_완료표시() {
        // given
        given(kafkaTemplate.send(anyString(), anyString(), anyString())).willReturn(CompletableFuture.completedFuture(null));

        // when
        int published = relay.publishPending();

        // then: 메시지 키는 전자책 ID
        assertThat(published).isEqualTo(3);
        InOrder order = inOrder(kafkaTemplate);
        order.verify(kafkaTemplate).send("ebook-event", "10", "{\"ebookId\":10}");
        order.verify(kafkaTemplate).send("ebook-event", "11", "{\"ebookId\":11}");
        order.verify(kafkaTemplate).send("ebook-event", "10", "{\"ebookId\":10}");
        assertThat(List.of(first, second, third)).allMatch(e -> e.getStatus() == OutboxStatus.PUBLISHED);
        assertThat(first.getPublishedAt()).isEqualTo(LocalDateTime.ofInstant(NOW, ZONE));
    }

    @Test
    @DisplayName("하나를 보내지 못하면 거기서 멈춘다. 뒤의 이벤트를 먼저 보내면 순서가 뒤바뀌기 때문이다")
    void publishPending_실패하면멈춤() {
        // given: 두 번째 이벤트에서 Kafka가 답하지 않는다
        given(kafkaTemplate.send("ebook-event", "10", "{\"ebookId\":10}")).willReturn(CompletableFuture.completedFuture(null));
        given(kafkaTemplate.send("ebook-event", "11", "{\"ebookId\":11}"))
                .willReturn(CompletableFuture.failedFuture(new TimeoutException("broker not available")));

        // when
        int published = relay.publishPending();

        // then: 첫 번째만 완료, 두 번째는 실패 기록과 함께 대기로 남고, 세 번째는 보내지 않는다
        assertThat(published).isEqualTo(1);
        assertThat(first.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        assertThat(second.isPending()).isTrue();
        assertThat(second.getAttemptCount()).isEqualTo(1);
        assertThat(second.getLastError()).isEqualTo("TimeoutException");
        assertThat(third.isPending()).isTrue();
        assertThat(third.getAttemptCount()).isZero();
        verify(kafkaTemplate, times(2)).send(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("보낼 이벤트가 없으면 Kafka를 부르지 않는다")
    void publishPending_없음() {
        // given
        given(repository.findByStatusOrderByIdAsc(any(OutboxStatus.class), any(Pageable.class))).willReturn(List.of());

        // when, then
        assertThat(relay.publishPending()).isZero();
        verify(kafkaTemplate, never()).send(anyString(), anyString(), anyString());
    }

    private OutboxEvent event(Long id, Long ebookId) {
        OutboxEvent event = OutboxEvent.pending("ebook-event", ebookId, "EBOOK_CHANGED", "{\"ebookId\":" + ebookId + "}");
        ReflectionTestUtils.setField(event, "id", id);
        given(repository.findById(id)).willReturn(Optional.of(event));
        return event;
    }
}
