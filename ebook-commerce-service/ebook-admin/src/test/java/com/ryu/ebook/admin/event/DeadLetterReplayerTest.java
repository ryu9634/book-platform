package com.ryu.ebook.admin.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.PartitionInfo;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.kafka.core.KafkaTemplate;

// Kafka 클라이언트가 제공하는 가짜 컨슈머(MockConsumer)로 읽은 위치와 커밋을 확인합니다.
class DeadLetterReplayerTest {

    private static final String TOPIC = "ebook-event";
    private static final String DLT = "ebook-event.DLT";
    private static final TopicPartition P0 = new TopicPartition(DLT, 0);
    private static final TopicPartition P1 = new TopicPartition(DLT, 1);

    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
    private FakeConsumer consumer;
    private DeadLetterReplayer replayer;

    @BeforeEach
    void setUp() {
        consumer = new FakeConsumer();
        consumer.updatePartitions(DLT, List.of(
                new PartitionInfo(DLT, 0, null, null, null), new PartitionInfo(DLT, 1, null, null, null)));
        consumer.updateBeginningOffsets(Map.of(P0, 0L, P1, 0L));
        consumer.updateEndOffsets(Map.of(P0, 0L, P1, 0L));
        replayer = new DeadLetterReplayer(() -> consumer, kafkaTemplate, TOPIC, DLT, Duration.ofSeconds(1));
        given(kafkaTemplate.send(anyString(), anyString(), anyString())).willReturn(CompletableFuture.completedFuture(null));
    }

    @Test
    @DisplayName("DLT가 비어 있으면 아무것도 보내지 않는다")
    void replay_비어있음() {
        // when, then
        assertThat(replayer.replay()).isZero();
        verify(kafkaTemplate, never()).send(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("쌓인 이벤트를 같은 키로 원래 토픽에 순서대로 다시 보내고, 보낸 데까지 읽은 위치를 커밋한다")
    void replay_다시보내고커밋() {
        // given: 0번 파티션에 2건, 1번 파티션에 1건
        deadLetters(Map.of(P0, 2L, P1, 1L),
                record(P0, 0, "10", "{\"ebookId\":10}"), record(P0, 1, "10", "{\"ebookId\":10}"),
                record(P1, 0, "11", "{\"ebookId\":11}"));

        // when
        int replayed = replayer.replay();

        // then
        assertThat(replayed).isEqualTo(3);
        verify(kafkaTemplate).send(TOPIC, "11", "{\"ebookId\":11}");
        InOrder order = inOrder(kafkaTemplate);
        order.verify(kafkaTemplate, org.mockito.Mockito.times(2)).send(TOPIC, "10", "{\"ebookId\":10}");
        assertThat(consumer.committed(Set.of(P0, P1)))
                .containsEntry(P0, new OffsetAndMetadata(2))
                .containsEntry(P1, new OffsetAndMetadata(1));
    }

    @Test
    @DisplayName("이미 다시 보낸 이벤트는 건너뛰고 그 뒤부터 보낸다")
    void replay_커밋된위치부터() {
        // given: 0번 파티션의 첫 이벤트는 지난번에 보냈다
        consumer.committedEarlier = Map.of(P0, new OffsetAndMetadata(1));
        deadLetters(Map.of(P0, 2L, P1, 0L), record(P0, 0, "10", "{\"ebookId\":10}"), record(P0, 1, "12", "{\"ebookId\":12}"));

        // when, then
        assertThat(replayer.replay()).isEqualTo(1);
        verify(kafkaTemplate).send(TOPIC, "12", "{\"ebookId\":12}");
        verify(kafkaTemplate, never()).send(TOPIC, "10", "{\"ebookId\":10}");
    }

    @Test
    @DisplayName("시작한 뒤에 DLT에 들어온 이벤트는 이번에 보내지 않는다. 다시 보낸 이벤트가 또 실패해도 끝없이 돌지 않는다")
    void replay_시작시점까지만() {
        // given: 시작할 때 끝 위치는 1인데, 읽는 사이 하나가 더 들어왔다
        deadLetters(Map.of(P0, 1L, P1, 0L), record(P0, 0, "10", "{\"ebookId\":10}"), record(P0, 1, "13", "{\"ebookId\":13}"));

        // when
        int replayed = replayer.replay();

        // then: 나중에 들어온 것은 보내지도, 읽었다고 커밋하지도 않는다
        assertThat(replayed).isEqualTo(1);
        verify(kafkaTemplate, never()).send(TOPIC, "13", "{\"ebookId\":13}");
        assertThat(consumer.committed(Set.of(P0))).containsEntry(P0, new OffsetAndMetadata(1));
    }

    @Test
    @DisplayName("다시 보내다 실패하면 예외를 던지되, 성공한 데까지는 커밋해 다음에 그 자리부터 잇는다")
    void replay_전송실패_성공한데까지커밋() {
        // given: 두 번째 이벤트 전송이 실패한다
        deadLetters(Map.of(P0, 2L, P1, 0L), record(P0, 0, "10", "{\"ebookId\":10}"), record(P0, 1, "14", "{\"ebookId\":14}"));
        given(kafkaTemplate.send(TOPIC, "14", "{\"ebookId\":14}"))
                .willReturn(CompletableFuture.failedFuture(new TimeoutException("broker down")));

        // when, then
        assertThatThrownBy(() -> replayer.replay()).isInstanceOf(DeadLetterReplayException.class);
        assertThat(consumer.committed(Set.of(P0))).containsEntry(P0, new OffsetAndMetadata(1));
    }

    @Test
    @DisplayName("아직 다시 보내지 않은 이벤트 수는 끝 위치에서 커밋된 위치를 뺀 값의 합이다")
    void backlog_남은수() {
        // given: 0번은 5건 중 2건을 보냈고, 1번은 4건을 하나도 보내지 않았다
        consumer.committedEarlier = Map.of(P0, new OffsetAndMetadata(2));
        consumer.updateEndOffsets(Map.of(P0, 5L, P1, 4L));

        // when, then
        assertThat(replayer.backlog()).isEqualTo(7);
    }

    /**
     * 가짜 컨슈머를 실제 Kafka처럼 보이게 두 가지를 바꿉니다.
     * - 파티션을 지정하면 가짜 컨슈머는 커밋 기록을 비웁니다. 실제로는 그룹의 커밋이 브로커에 남아 있으므로, 지난 실행의 커밋을 다시 넣습니다.
     * - 재처리기가 컨슈머를 닫은 뒤에도 커밋된 위치를 확인할 수 있게 닫지 않습니다.
     */
    private static class FakeConsumer extends MockConsumer<String, String> {

        private Map<TopicPartition, OffsetAndMetadata> committedEarlier = Map.of();

        FakeConsumer() {
            super("earliest");
        }

        @Override
        public synchronized void assign(Collection<TopicPartition> partitions) {
            super.assign(partitions);
            if (!committedEarlier.isEmpty()) {
                super.commitSync(committedEarlier);
            }
        }

        @Override
        public synchronized void close() {
        }
    }

    // 가짜 컨슈머는 파티션이 지정된 뒤에만 레코드를 넣을 수 있어, 첫 poll 때 넣습니다.
    @SafeVarargs
    private void deadLetters(Map<TopicPartition, Long> endOffsets, ConsumerRecord<String, String>... records) {
        consumer.updateEndOffsets(endOffsets);
        consumer.schedulePollTask(() -> List.of(records).forEach(consumer::addRecord));
    }

    private ConsumerRecord<String, String> record(TopicPartition partition, long offset, String key, String value) {
        return new ConsumerRecord<>(partition.topic(), partition.partition(), offset, key, value);
    }
}
