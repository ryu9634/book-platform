package com.ryu.ebook.admin.event;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.PartitionInfo;
import org.apache.kafka.common.TopicPartition;
import org.springframework.kafka.core.KafkaTemplate;

/**
 * DLT에 쌓인 이벤트를 원래 토픽으로 다시 보냅니다(재처리). 실패 원인을 고친 뒤 관리자가 직접 실행합니다.
 *
 * - 늘 떠 있는 리스너가 아니라, 실행할 때만 컨슈머를 만들어 읽고 닫습니다. 자동으로 돌리면 원인이 그대로일 때
 *   "실패 → DLT → 다시 보냄 → 실패"가 끝없이 되풀이됩니다.
 * - 시작할 때 DLT의 끝 위치를 적어 두고 거기까지만 읽습니다. 다시 보낸 이벤트가 또 실패해 DLT에 들어와도 이번 실행에서는 읽지 않습니다.
 * - 어디까지 다시 보냈는지는 전용 컨슈머 그룹의 읽은 위치로 기억합니다. 다시 보내는 데 성공한 것까지만 커밋하므로,
 *   중간에 실패하면 다음 실행 때 그 자리부터 이어서 보냅니다.
 * - 원래 토픽으로 보내면 검색 색인과 임베딩 두 그룹이 모두 다시 받습니다. 한쪽만 실패했더라도 색인은 같은 ID를 덮어쓰므로 결과는 같습니다.
 */
@Slf4j
public class DeadLetterReplayer {

    static final String GROUP_ID = "ebook-dlt-replayer";

    private static final Duration POLL_INTERVAL = Duration.ofMillis(500);
    // 가져오기가 계속 실패할 때 끝없이 돌지 않게 하는 한도
    private static final Duration MAX_RUN_TIME = Duration.ofMinutes(1);

    private final Supplier<Consumer<String, String>> consumerSupplier;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final String originalTopic;
    private final String deadLetterTopic;
    private final Duration timeout;

    public DeadLetterReplayer(Supplier<Consumer<String, String>> consumerSupplier, KafkaTemplate<String, String> kafkaTemplate,
            String originalTopic, String deadLetterTopic, Duration timeout) {
        this.consumerSupplier = consumerSupplier;
        this.kafkaTemplate = kafkaTemplate;
        this.originalTopic = originalTopic;
        this.deadLetterTopic = deadLetterTopic;
        this.timeout = timeout;
    }

    // 아직 다시 보내지 않은 DLT 이벤트 수
    public long backlog() {
        try (Consumer<String, String> consumer = consumerSupplier.get()) {
            List<TopicPartition> partitions = assign(consumer);
            Map<TopicPartition, Long> endOffsets = consumer.endOffsets(partitions, timeout);
            long backlog = 0;
            for (TopicPartition partition : partitions) {
                backlog += Math.max(0, endOffsets.get(partition) - consumer.position(partition, timeout));
            }
            return backlog;
        } catch (KafkaException e) {
            throw new DeadLetterReplayException("DLT 상태를 읽지 못했습니다.", e);
        }
    }

    // 다시 보낸 이벤트 수를 돌려줍니다. 버튼을 연달아 눌러도 같은 이벤트를 두 번 보내지 않게 한 번에 하나만 실행합니다.
    public synchronized int replay() {
        try (Consumer<String, String> consumer = consumerSupplier.get()) {
            List<TopicPartition> partitions = assign(consumer);
            Map<TopicPartition, Long> endOffsets = consumer.endOffsets(partitions, timeout);
            Map<TopicPartition, OffsetAndMetadata> replayedUntil = new HashMap<>();
            long deadline = System.nanoTime() + MAX_RUN_TIME.toNanos();
            int replayed = 0;
            try {
                while (hasRemaining(consumer, endOffsets) && System.nanoTime() < deadline) {
                    for (ConsumerRecord<String, String> record : consumer.poll(POLL_INTERVAL)) {
                        TopicPartition partition = new TopicPartition(record.topic(), record.partition());
                        if (record.offset() >= endOffsets.get(partition)) {
                            continue;
                        }
                        // 받았다는 답을 기다린 뒤에야 읽은 위치를 옮깁니다. 키를 그대로 줘서 같은 전자책의 이벤트 순서를 지킵니다.
                        kafkaTemplate.send(originalTopic, record.key(), record.value())
                                .get(timeout.toMillis(), TimeUnit.MILLISECONDS);
                        replayedUntil.put(partition, new OffsetAndMetadata(record.offset() + 1));
                        replayed++;
                    }
                }
            } finally {
                if (!replayedUntil.isEmpty()) {
                    consumer.commitSync(replayedUntil, timeout);
                }
            }
            log.info("dead letters replayed. topic={}, count={}", deadLetterTopic, replayed);
            return replayed;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new DeadLetterReplayException("DLT 재처리가 중단됐습니다.", e);
        } catch (ExecutionException | TimeoutException | KafkaException e) {
            throw new DeadLetterReplayException("DLT 이벤트를 다시 보내지 못했습니다.", e);
        }
    }

    // 구독(subscribe) 대신 파티션을 직접 지정합니다. 혼자 읽고 바로 닫는 컨슈머라 그룹 리밸런싱을 기다릴 이유가 없습니다.
    // 읽기 시작하는 위치는 이 그룹이 커밋해 둔 위치이고, 처음이면 맨 앞입니다(auto.offset.reset=earliest).
    private List<TopicPartition> assign(Consumer<String, String> consumer) {
        List<PartitionInfo> infos = consumer.partitionsFor(deadLetterTopic, timeout);
        List<TopicPartition> partitions = infos == null ? List.of() : infos.stream()
                .map(info -> new TopicPartition(info.topic(), info.partition()))
                .toList();
        consumer.assign(partitions);
        return partitions;
    }

    private boolean hasRemaining(Consumer<String, String> consumer, Map<TopicPartition, Long> endOffsets) {
        return endOffsets.entrySet().stream()
                .anyMatch(entry -> consumer.position(entry.getKey(), timeout) < entry.getValue());
    }
}
