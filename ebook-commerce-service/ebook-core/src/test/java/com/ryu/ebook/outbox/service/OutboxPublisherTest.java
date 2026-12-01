package com.ryu.ebook.outbox.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ryu.ebook.ebook.event.EbookChangedEvent;
import com.ryu.ebook.outbox.domain.OutboxEvent;
import com.ryu.ebook.outbox.domain.OutboxStatus;
import com.ryu.ebook.outbox.repository.OutboxEventRepository;
import com.ryu.ebook.support.TestcontainersConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

// 아웃박스 저장이 부른 쪽의 트랜잭션에 묶이는지 실제 Oracle에서 확인합니다.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class OutboxPublisherTest {

    @Autowired OutboxPublisher outboxPublisher;
    @Autowired OutboxEventRepository outboxEventRepository;
    @Autowired TransactionTemplate transactionTemplate;
    @Autowired JdbcTemplate jdbcTemplate;

    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("DELETE FROM OUTBOX_EVENT");
    }

    @Test
    @DisplayName("트랜잭션 없이 부르면 저장하지 않고 예외를 던진다 (전파 옵션 MANDATORY)")
    void publish_트랜잭션없음_예외() {
        // when, then
        assertThatThrownBy(() -> outboxPublisher.publish(EbookChangedEvent.TOPIC, 10L, EbookChangedEvent.TYPE,
                new EbookChangedEvent(10L))).isInstanceOf(IllegalTransactionStateException.class);
        assertThat(outboxEventRepository.count()).isZero();
    }

    @Test
    @DisplayName("트랜잭션이 커밋되면 이벤트가 발행 대기로 저장되고, 본문은 JSON이다")
    void publish_커밋_저장() {
        // when
        transactionTemplate.executeWithoutResult(status -> outboxPublisher.publish(EbookChangedEvent.TOPIC, 10L,
                EbookChangedEvent.TYPE, new EbookChangedEvent(10L)));

        // then
        OutboxEvent saved = outboxEventRepository.findByStatusOrderByIdAsc(OutboxStatus.PENDING, PageRequest.of(0, 10)).get(0);
        assertThat(saved.getTopic()).isEqualTo("ebook-event");
        assertThat(saved.getAggregateId()).isEqualTo(10L);
        assertThat(saved.getEventType()).isEqualTo("EBOOK_CHANGED");
        assertThat(saved.getPayload()).isEqualTo("{\"ebookId\":10}");
    }

    @Test
    @DisplayName("트랜잭션이 롤백되면 이벤트도 남지 않는다. 업무 데이터와 이벤트가 함께 저장되거나 함께 취소된다")
    void publish_롤백_저장안됨() {
        // when
        transactionTemplate.executeWithoutResult(status -> {
            outboxPublisher.publish(EbookChangedEvent.TOPIC, 10L, EbookChangedEvent.TYPE, new EbookChangedEvent(10L));
            status.setRollbackOnly();
        });

        // then
        assertThat(outboxEventRepository.count()).isZero();
    }

    @Test
    @DisplayName("발행 대기 이벤트는 저장된 순서대로 읽는다")
    void findPending_저장순서() {
        // given
        transactionTemplate.executeWithoutResult(status -> {
            for (long ebookId = 1; ebookId <= 3; ebookId++) {
                outboxPublisher.publish(EbookChangedEvent.TOPIC, ebookId, EbookChangedEvent.TYPE, new EbookChangedEvent(ebookId));
            }
        });

        // when, then
        assertThat(outboxEventRepository.findByStatusOrderByIdAsc(OutboxStatus.PENDING, PageRequest.of(0, 2)))
                .extracting(OutboxEvent::getAggregateId).containsExactly(1L, 2L);
        assertThat(outboxEventRepository.countByStatus(OutboxStatus.PENDING)).isEqualTo(3);
    }
}
