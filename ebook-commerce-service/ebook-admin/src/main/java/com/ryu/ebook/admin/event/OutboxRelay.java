package com.ryu.ebook.admin.event;

import com.ryu.ebook.outbox.domain.OutboxEvent;
import com.ryu.ebook.outbox.domain.OutboxStatus;
import com.ryu.ebook.outbox.repository.OutboxEventRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 아웃박스 발행기(Polling Publisher). 아직 보내지 않은 이벤트를 저장된 순서대로 Kafka로 보냅니다.
 *
 * - Kafka가 받았다는 답을 기다린 뒤(send().get()) 발행 완료로 표시합니다. 답을 기다리지 않고 표시하면 실제로는 못 보낸 이벤트를 잃습니다.
 * - 보낸 뒤 표시하기 전에 앱이 죽으면 다음에 같은 이벤트를 한 번 더 보냅니다(최소 한 번 전달).
 *   그래서 받는 쪽은 같은 이벤트를 두 번 받아도 결과가 같아야 합니다.
 * - 하나가 실패하면 그 뒤 이벤트를 보내지 않고 멈춥니다. 건너뛰고 보내면 같은 전자책의 이벤트 순서가 뒤바뀔 수 있습니다.
 * - Kafka 전송은 트랜잭션 밖에서 하고, 표시만 이벤트마다 짧은 트랜잭션으로 합니다.
 * - 발행기는 한 대에서만 돌린다고 가정합니다(정기 작업은 관리자 앱 한 대). 여러 대면 같은 이벤트를 함께 읽어 중복 전송이 늘어납니다.
 */
@Slf4j
@RequiredArgsConstructor
public class OutboxRelay {

    private final OutboxEventRepository outboxEventRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final TransactionTemplate transactionTemplate;
    private final EbookEventProperties properties;
    private final Clock clock;

    @Scheduled(fixedDelayString = "${ebook.event.relay-delay:1s}")
    public void publishPendingOnSchedule() {
        publishPending();
    }

    // 보낸 이벤트 수를 돌려줍니다.
    public int publishPending() {
        List<OutboxEvent> pending = outboxEventRepository.findByStatusOrderByIdAsc(OutboxStatus.PENDING,
                PageRequest.of(0, properties.relayBatch()));
        int published = 0;
        for (OutboxEvent event : pending) {
            if (!send(event)) {
                break;
            }
            published++;
        }
        return published;
    }

    private boolean send(OutboxEvent event) {
        try {
            // 메시지 키를 전자책 ID로 줘서 같은 전자책의 이벤트가 같은 파티션에 순서대로 들어가게 합니다.
            kafkaTemplate.send(event.getTopic(), String.valueOf(event.getAggregateId()), event.getPayload())
                    .get(properties.sendTimeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException | TimeoutException | RuntimeException e) {
            String cause = e.getCause() == null ? e.getClass().getSimpleName() : e.getCause().getClass().getSimpleName();
            log.warn("outbox publish failed. outboxEventId={}, cause={}", event.getId(), cause);
            update(event.getId(), saved -> saved.recordFailure(cause));
            return false;
        }
        update(event.getId(), saved -> saved.markPublished(LocalDateTime.now(clock)));
        return true;
    }

    private void update(Long outboxEventId, java.util.function.Consumer<OutboxEvent> change) {
        transactionTemplate.executeWithoutResult(status ->
                outboxEventRepository.findById(outboxEventId).ifPresent(change));
    }
}
