package com.ryu.ebook.outbox.domain;

import com.ryu.ebook.global.common.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 아직 보내지 않았거나 이미 보낸 이벤트 한 건. 업무 데이터와 같은 트랜잭션으로 저장됩니다.
@Getter
@Entity
@Table(name = "OUTBOX_EVENT")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OutboxEvent extends BaseTimeEntity {

    private static final int MAX_ERROR_LENGTH = 500;

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "OUTBOX_EVENT_SEQ_GENERATOR")
    @SequenceGenerator(name = "OUTBOX_EVENT_SEQ_GENERATOR", sequenceName = "OUTBOX_EVENT_SEQ", allocationSize = 50)
    @Column(name = "OUTBOX_EVENT_ID")
    private Long id;

    // 숫자 ID와 별개로 밖에 내보내는 고유 ID. 이벤트를 받은 쪽이 같은 이벤트를 두 번 받았는지 가려낼 때 씁니다.
    @Column(nullable = false, length = 36)
    private String eventKey;

    @Column(nullable = false, length = 100)
    private String topic;

    @Column(nullable = false)
    private Long aggregateId;

    @Column(nullable = false, length = 50)
    private String eventType;

    @Column(nullable = false, length = 4000)
    private String payload;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OutboxStatus status;

    @Column(nullable = false)
    private int attemptCount;

    @Column(length = 500)
    private String lastError;

    private LocalDateTime publishedAt;

    private OutboxEvent(String topic, Long aggregateId, String eventType, String payload) {
        this.eventKey = UUID.randomUUID().toString();
        this.topic = topic;
        this.aggregateId = aggregateId;
        this.eventType = eventType;
        this.payload = payload;
        this.status = OutboxStatus.PENDING;
    }

    public static OutboxEvent pending(String topic, Long aggregateId, String eventType, String payload) {
        return new OutboxEvent(topic, aggregateId, eventType, payload);
    }

    public boolean isPending() {
        return status == OutboxStatus.PENDING;
    }

    public void markPublished(LocalDateTime now) {
        this.status = OutboxStatus.PUBLISHED;
        this.publishedAt = now;
        this.attemptCount++;
        this.lastError = null;
    }

    // 보내지 못했습니다. PENDING으로 남겨 다음 차례에 다시 보냅니다.
    public void recordFailure(String error) {
        this.attemptCount++;
        this.lastError = error == null || error.length() <= MAX_ERROR_LENGTH ? error : error.substring(0, MAX_ERROR_LENGTH);
    }
}
