package com.ryu.ebook.admin.event;

import com.ryu.ebook.ebook.domain.Ebook;
import com.ryu.ebook.ebook.event.EbookChangedEvent;
import com.ryu.ebook.ebook.repository.EbookRepository;
import com.ryu.ebook.ebook.search.EbookSearchClient;
import com.ryu.ebook.ebook.vector.EbookVectorClient;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import tools.jackson.databind.json.JsonMapper;

/**
 * 전자책 변경 이벤트를 받아 검색 색인과 임베딩을 갱신합니다.
 *
 * - 리스너 둘이 같은 토픽을 서로 다른 컨슈머 그룹으로 읽습니다. 그룹마다 따로 읽은 위치를 기억하므로,
 *   임베딩 모델이 죽어 임베딩 쪽이 밀려도 검색 색인은 영향을 받지 않습니다.
 * - 이벤트에는 ID만 있고 내용은 DB에서 다시 읽습니다. 색인은 같은 ID를 덮어쓰므로 같은 이벤트를 두 번 받아도 결과가 같습니다(멱등).
 *   그래서 처리한 이벤트 ID를 따로 기록해 두지 않습니다.
 * - 실패하면 예외를 그대로 던집니다. 오류 처리기(EbookEventConfig)가 정해진 횟수만큼 다시 시도하고, 그래도 안 되면 DLT로 보냅니다.
 *   리스너가 정상으로 끝나야 읽은 위치가 커밋되므로(ack-mode: record), 실패한 이벤트를 조용히 건너뛰지 않습니다.
 */
@Slf4j
@RequiredArgsConstructor
public class EbookChangedConsumer {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final EbookRepository ebookRepository;
    private final EbookSearchClient searchClient;
    private final EbookVectorClient vectorClient;

    @KafkaListener(topics = EbookChangedEvent.TOPIC, groupId = "ebook-search-indexer")
    public void indexForSearch(String payload) {
        find(payload).ifPresent(ebook -> {
            searchClient.index(List.of(ebook));
            log.info("ebook indexed for search by event. ebookId={}", ebook.getId());
        });
    }

    @KafkaListener(topics = EbookChangedEvent.TOPIC, groupId = "ebook-vector-indexer")
    public void indexForVector(String payload) {
        find(payload).ifPresent(ebook -> {
            vectorClient.index(List.of(ebook));
            log.info("ebook embedded by event. ebookId={}", ebook.getId());
        });
    }

    // 전자책은 물리 삭제하지 않지만, 없는 ID가 오면 다시 시도해도 소용없으므로 건너뜁니다.
    private Optional<Ebook> find(String payload) {
        EbookChangedEvent event = JSON.readValue(payload, EbookChangedEvent.class);
        Optional<Ebook> ebook = ebookRepository.findById(event.ebookId());
        if (ebook.isEmpty()) {
            log.warn("ebook changed event skipped. ebook not found. ebookId={}", event.ebookId());
        }
        return ebook;
    }
}
