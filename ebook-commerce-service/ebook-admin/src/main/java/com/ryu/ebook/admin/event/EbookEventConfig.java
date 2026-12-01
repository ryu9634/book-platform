package com.ryu.ebook.admin.event;

import com.ryu.ebook.ebook.event.EbookChangedEvent;
import com.ryu.ebook.ebook.repository.EbookRepository;
import com.ryu.ebook.ebook.search.EbookSearchClient;
import com.ryu.ebook.ebook.search.EbookSearchIndexer;
import com.ryu.ebook.ebook.vector.EbookVectorClient;
import com.ryu.ebook.ebook.vector.EbookVectorIndexer;
import com.ryu.ebook.outbox.domain.OutboxStatus;
import com.ryu.ebook.outbox.repository.OutboxEventRepository;
import com.ryu.ebook.outbox.service.OutboxPublisher;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.backoff.FixedBackOff;

/**
 * 전자책 변경 이벤트 구성. ebook.event.enabled 값에 따라 둘 중 하나로 동작합니다.
 * - true: 아웃박스에 저장 → 발행기가 Kafka로 전송 → 컨슈머가 색인
 * - false: Kafka 없이 커밋 직후에 바로 색인
 */
@Configuration
@EnableConfigurationProperties(EbookEventProperties.class)
public class EbookEventConfig {

    @Bean
    @ConditionalOnProperty(prefix = "ebook.event", name = "enabled", havingValue = "false", matchIfMissing = true)
    public EbookChangeNotifier directEbookChangeNotifier(EbookSearchIndexer searchIndexer, EbookVectorIndexer vectorIndexer) {
        return new DirectEbookChangeNotifier(searchIndexer, vectorIndexer);
    }

    @Configuration
    @ConditionalOnProperty(prefix = "ebook.event", name = "enabled", havingValue = "true")
    static class KafkaEventConfig {

        static final String DEAD_LETTER_SUFFIX = ".DLT";

        @Bean
        EbookChangeNotifier outboxEbookChangeNotifier(OutboxPublisher outboxPublisher) {
            return new OutboxEbookChangeNotifier(outboxPublisher);
        }

        @Bean
        OutboxRelay outboxRelay(OutboxEventRepository outboxEventRepository, KafkaTemplate<String, String> kafkaTemplate,
                PlatformTransactionManager transactionManager, EbookEventProperties properties, Clock clock) {
            return new OutboxRelay(outboxEventRepository, kafkaTemplate, new TransactionTemplate(transactionManager),
                    properties, clock);
        }

        @Bean
        EbookChangedConsumer ebookChangedConsumer(EbookRepository ebookRepository, EbookSearchClient searchClient,
                EbookVectorClient vectorClient) {
            return new EbookChangedConsumer(ebookRepository, searchClient, vectorClient);
        }

        @Bean
        OutboxCleaner outboxCleaner(OutboxEventRepository outboxEventRepository, EbookEventProperties properties, Clock clock) {
            return new OutboxCleaner(outboxEventRepository, properties, clock);
        }

        /**
         * DLT 재처리기. 리스너와 같은 접속 설정에 그룹 ID만 바꾼 컨슈머를 실행할 때마다 새로 만듭니다.
         * (KafkaConsumer는 여러 스레드가 함께 쓸 수 없어, 하나를 만들어 두고 돌려 쓰지 않습니다.)
         */
        @Bean
        DeadLetterReplayer deadLetterReplayer(ConsumerFactory<?, ?> consumerFactory, KafkaTemplate<String, String> kafkaTemplate,
                EbookEventProperties properties) {
            Map<String, Object> config = new HashMap<>(consumerFactory.getConfigurationProperties());
            config.put(ConsumerConfig.GROUP_ID_CONFIG, DeadLetterReplayer.GROUP_ID);
            config.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
            config.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
            config.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
            config.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
            return new DeadLetterReplayer(() -> new KafkaConsumer<>(config), kafkaTemplate, EbookChangedEvent.TOPIC,
                    EbookChangedEvent.TOPIC + DEAD_LETTER_SUFFIX, properties.sendTimeout());
        }

        // 아직 보내지 못한 이벤트 수. 이 값이 계속 쌓이면 Kafka에 붙지 못하고 있다는 뜻입니다.
        // 게이지는 지표를 읽어 갈 때마다 값을 다시 계산합니다(여기서는 count 쿼리 한 번).
        @Bean
        MeterBinder outboxPendingGauge(OutboxEventRepository outboxEventRepository) {
            return registry -> Gauge.builder("ebook.outbox.pending", outboxEventRepository,
                            repository -> repository.countByStatus(OutboxStatus.PENDING))
                    .description("아직 Kafka로 보내지 못한 아웃박스 이벤트 수")
                    .register(registry);
        }

        // 토픽이 없으면 만듭니다. 파티션 3개: 전자책 ID가 키라 같은 전자책의 이벤트는 늘 같은 파티션에 들어갑니다.
        @Bean
        NewTopic ebookEventTopic() {
            return TopicBuilder.name(EbookChangedEvent.TOPIC).partitions(3).replicas(1).build();
        }

        // 다시 시도해도 실패한 이벤트가 가는 곳(Dead Letter Topic). 원본과 파티션 수를 맞춰 같은 파티션 번호로 보낼 수 있게 합니다.
        @Bean
        NewTopic ebookEventDeadLetterTopic() {
            return TopicBuilder.name(EbookChangedEvent.TOPIC + DEAD_LETTER_SUFFIX).partitions(3).replicas(1).build();
        }

        /**
         * 컨슈머 오류 처리. 정해진 간격으로 정해진 횟수만큼 다시 시도하고, 그래도 실패하면 "{토픽}.DLT"로 보낸 뒤 다음 이벤트로 넘어갑니다.
         * 실패한 이벤트 하나가 그 뒤의 이벤트를 영원히 막지 않게 하면서, 버리지도 않습니다. DLT에 쌓인 이벤트는 원인을 고친 뒤 관리자 화면에서 다시 처리합니다(DeadLetterReplayer).
         * 이 빈이 있으면 Spring Boot가 리스너 컨테이너에 자동으로 넣어 줍니다.
         */
        @Bean
        DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> kafkaTemplate, EbookEventProperties properties) {
            // 보낼 토픽을 직접 정합니다. 라이브러리 기본 이름은 버전에 따라 다릅니다(이 버전은 "{토픽}-dlt").
            // 위에서 만든 "{토픽}.DLT"의, 원본과 같은 번호의 파티션으로 보냅니다.
            DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafkaTemplate,
                    (record, exception) -> new TopicPartition(record.topic() + DEAD_LETTER_SUFFIX, record.partition()));
            return new DefaultErrorHandler(recoverer,
                    new FixedBackOff(properties.retryInterval().toMillis(), properties.maxRetries()));
        }
    }
}
