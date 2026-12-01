package com.ryu.ebook.admin.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import com.ryu.ebook.admin.ebook.dto.EbookForm;
import com.ryu.ebook.admin.ebook.service.EbookAdminService;
import com.ryu.ebook.admin.support.KafkaTestcontainersConfiguration;
import com.ryu.ebook.ebook.domain.Ebook;
import com.ryu.ebook.ebook.domain.EbookStatus;
import com.ryu.ebook.ebook.event.EbookChangedEvent;
import com.ryu.ebook.ebook.search.EbookSearchClient;
import com.ryu.ebook.ebook.search.SearchUnavailableException;
import com.ryu.ebook.ebook.vector.EbookVectorClient;
import com.ryu.ebook.outbox.domain.OutboxEvent;
import com.ryu.ebook.outbox.domain.OutboxStatus;
import com.ryu.ebook.outbox.repository.OutboxEventRepository;
import com.ryu.ebook.support.RedisTestcontainersConfiguration;
import com.ryu.ebook.support.TestcontainersConfiguration;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.kafka.autoconfigure.KafkaConnectionDetails;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * 전자책 변경 이벤트가 아웃박스 → Kafka → 컨슈머로 흐르는지 실제 Oracle과 Kafka에서 확인합니다.
 * 검색 엔진과 벡터 저장소만 대역으로 바꿉니다. 정기 작업은 꺼 두고(test 프로필) 발행기를 직접 부릅니다.
 */
@Import({TestcontainersConfiguration.class, RedisTestcontainersConfiguration.class, KafkaTestcontainersConfiguration.class})
@ActiveProfiles("test")
@SpringBootTest(properties = {"ebook.event.enabled=true", "ebook.event.retry-interval=100ms", "ebook.event.max-retries=2"})
class EbookEventFlowTest {

    @Autowired EbookAdminService ebookAdminService;
    @Autowired OutboxRelay outboxRelay;
    @Autowired OutboxEventRepository outboxEventRepository;
    @Autowired OutboxCleaner outboxCleaner;
    @Autowired DeadLetterReplayer deadLetterReplayer;
    @Autowired KafkaConnectionDetails kafkaConnectionDetails;
    @Autowired JdbcTemplate jdbcTemplate;

    @MockitoBean EbookSearchClient searchClient;
    @MockitoBean EbookVectorClient vectorClient;

    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("DELETE FROM OUTBOX_EVENT");
        jdbcTemplate.update("DELETE FROM EBOOK");
    }

    @Test
    @DisplayName("전자책을 등록하면 이벤트가 아웃박스에 쌓이고, 발행기가 보내면 두 컨슈머 그룹이 각각 받아 검색 색인과 임베딩을 갱신한다")
    void 등록_아웃박스_발행_소비() {
        // when: 전자책 등록. 이 시점에는 아직 아무것도 색인하지 않는다
        Long ebookId = ebookAdminService.register(form("9780000000911", "이벤트로 색인되는 책"));

        // then: 전자책과 같은 트랜잭션으로 이벤트가 발행 대기로 저장됐다
        List<OutboxEvent> pending = outboxEventRepository.findByStatusOrderByIdAsc(OutboxStatus.PENDING, PageRequest.of(0, 10));
        assertThat(pending).singleElement().satisfies(event -> {
            assertThat(event.getAggregateId()).isEqualTo(ebookId);
            assertThat(event.getEventType()).isEqualTo(EbookChangedEvent.TYPE);
        });

        // when: 발행
        assertThat(outboxRelay.publishPending()).isEqualTo(1);

        // then: 발행 완료로 바뀌고, 다시 불러도 또 보내지 않으며, 두 그룹이 같은 이벤트를 각자 처리한다
        assertThat(outboxEventRepository.countByStatus(OutboxStatus.PENDING)).isZero();
        assertThat(outboxRelay.publishPending()).isZero();
        verify(searchClient, timeout(30_000)).index(argThat(onlyEbook(ebookId)));
        verify(vectorClient, timeout(30_000)).index(argThat(onlyEbook(ebookId)));
    }

    @Test
    @DisplayName("상태를 바꾸면 그 전자책의 이벤트가 하나 더 쌓이고, 컨슈머는 DB의 최신 상태로 다시 색인한다")
    void 상태변경_최신상태로색인() {
        // given
        Long ebookId = ebookAdminService.register(form("9780000000912", "숨길 책"));
        outboxRelay.publishPending();
        verify(searchClient, timeout(30_000)).index(argThat(onlyEbook(ebookId)));
        reset(searchClient);

        // when
        ebookAdminService.changeStatus(ebookId, EbookStatus.HIDDEN);
        outboxRelay.publishPending();

        // then
        verify(searchClient, timeout(30_000)).index(argThat(ebooks ->
                ebooks.size() == 1 && ebooks.iterator().next().getStatus() == EbookStatus.HIDDEN));
    }

    @Test
    @DisplayName("컨슈머가 계속 실패하면 정해진 횟수만큼 다시 시도한 뒤 DLT로 보내고, 그 뒤 이벤트는 정상 처리한다")
    void 계속실패_재시도후DLT() {
        // given: 검색 색인이 계속 실패한다
        willThrow(new SearchUnavailableException("검색 엔진 연결 실패")).given(searchClient).index(anyCollection());
        Long failedId = ebookAdminService.register(form("9780000000913", "색인에 실패하는 책"));
        outboxRelay.publishPending();

        // then: 처음 1번 + 재시도 2번, 그리고 DLT에 그 이벤트가 들어온다
        verify(searchClient, timeout(30_000).times(3)).index(anyCollection());
        assertThat(readDeadLetters()).anySatisfy(record -> {
            assertThat(record.key()).isEqualTo(String.valueOf(failedId));
            assertThat(record.value()).isEqualTo("{\"ebookId\":" + failedId + "}");
        });

        // when: 검색 엔진이 복구된 뒤 다른 전자책이 등록된다
        reset(searchClient);
        Long nextId = ebookAdminService.register(form("9780000000914", "그 뒤에 등록한 책"));
        outboxRelay.publishPending();

        // then: 실패한 이벤트에 막히지 않고 처리된다
        verify(searchClient, timeout(30_000).atLeast(1)).index(argThat(onlyEbook(nextId)));

        // when: 원인이 고쳐졌으니 DLT의 이벤트를 원래 토픽으로 다시 보낸다
        assertThat(deadLetterReplayer.backlog()).isEqualTo(1);
        assertThat(deadLetterReplayer.replay()).isEqualTo(1);

        // then: 이번에는 색인되고, 다시 보낸 것은 또 보내지 않는다
        verify(searchClient, timeout(30_000).atLeast(1)).index(argThat(onlyEbook(failedId)));
        assertThat(deadLetterReplayer.backlog()).isZero();
        assertThat(deadLetterReplayer.replay()).isZero();
    }

    @Test
    @DisplayName("아웃박스 정리는 기준 시각 전에 발행을 마친 이벤트만 지우고, 아직 보내지 않은 이벤트는 남긴다")
    void 아웃박스정리_발행완료만() {
        // given: 하나는 발행했고 하나는 아직 대기 중이다
        ebookAdminService.register(form("9780000000915", "발행한 책"));
        outboxRelay.publishPending();
        ebookAdminService.register(form("9780000000916", "아직 대기 중인 책"));

        // when, then: 기준 시각이 발행 전이면 지우지 않는다
        assertThat(outboxCleaner.deletePublishedBefore(LocalDateTime.now().minusDays(1))).isZero();

        // when
        int deleted = outboxCleaner.deletePublishedBefore(LocalDateTime.now().plusDays(1));

        // then
        assertThat(deleted).isEqualTo(1);
        assertThat(outboxEventRepository.countByStatus(OutboxStatus.PUBLISHED)).isZero();
        assertThat(outboxEventRepository.countByStatus(OutboxStatus.PENDING)).isEqualTo(1);
    }

    private org.mockito.ArgumentMatcher<Collection<Ebook>> onlyEbook(Long ebookId) {
        return ebooks -> ebooks.size() == 1 && ebookId.equals(ebooks.iterator().next().getId());
    }

    // DLT를 처음부터 읽습니다. 테스트 전용 컨슈머 그룹을 써서 앱의 컨슈머와 섞이지 않게 합니다.
    private List<ConsumerRecord<String, String>> readDeadLetters() {
        Map<String, Object> config = Map.of(
                "bootstrap.servers", String.join(",", kafkaConnectionDetails.getBootstrapServers()),
                "group.id", "dlt-test-reader",
                "auto.offset.reset", "earliest",
                "key.deserializer", StringDeserializer.class.getName(),
                "value.deserializer", StringDeserializer.class.getName());
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(config)) {
            consumer.subscribe(List.of(EbookChangedEvent.TOPIC + ".DLT"));
            List<ConsumerRecord<String, String>> records = new java.util.ArrayList<>();
            long deadline = System.currentTimeMillis() + 30_000;
            while (records.isEmpty() && System.currentTimeMillis() < deadline) {
                ConsumerRecords<String, String> polled = consumer.poll(Duration.ofMillis(500));
                polled.forEach(records::add);
            }
            return records;
        }
    }

    private EbookForm form(String isbn, String title) {
        EbookForm form = new EbookForm();
        form.setIsbn(isbn);
        form.setTitle(title);
        form.setAuthor("저자");
        form.setPrice(10000L);
        form.setSalePrice(9000L);
        return form;
    }
}
