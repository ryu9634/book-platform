package com.ryu.ebook.ebook.vector;

import com.ryu.ebook.ebook.domain.Ebook;
import com.ryu.ebook.ebook.domain.EbookStatus;
import com.ryu.ebook.ebook.search.SearchUnavailableException;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;

/**
 * 전자책 소개를 임베딩해 pgvector에 저장하고, 질문과 뜻이 가까운 전자책을 찾습니다.
 * - 전자책 한 권이 문서 하나입니다. 소개 글이 길어야 4,000자라 여러 조각으로 나누지 않습니다.
 * - 문서 ID는 전자책 ID로 만든 고정 UUID입니다. 같은 책을 다시 색인하면 새 행이 생기지 않고 덮어씁니다.
 * - 메타데이터 조건은 문자열을 이어 붙이지 않고 FilterExpressionBuilder로 만듭니다(필터 인젝션 방지).
 * - 저장소는 처음 쓸 때 연결합니다. 앱이 뜰 때 연결하면 PostgreSQL이 죽어 있을 때 앱 전체가 뜨지 못합니다.
 */
@Slf4j
public class PgVectorEbookVectorClient implements EbookVectorClient {

    static final String EBOOK_ID = "ebookId";
    static final String STATUS = "status";

    private final Supplier<VectorStore> vectorStoreFactory;
    private final double similarityThreshold;
    private volatile VectorStore vectorStore;

    public PgVectorEbookVectorClient(Supplier<VectorStore> vectorStoreFactory, double similarityThreshold) {
        this.vectorStoreFactory = vectorStoreFactory;
        this.similarityThreshold = similarityThreshold;
    }

    @Override
    public List<Long> searchSimilar(String query, Set<EbookStatus> statuses, int topK) {
        try {
            List<Document> documents = store().similaritySearch(SearchRequest.builder()
                    .query(query)
                    .topK(topK)
                    .similarityThreshold(similarityThreshold)
                    .filterExpression(new FilterExpressionBuilder()
                            .in(STATUS, statuses.stream().map(EbookStatus::name).map(Object.class::cast).toList())
                            .build())
                    .build());
            return documents == null ? List.of() : documents.stream()
                    .map(document -> document.getMetadata().get(EBOOK_ID))
                    .filter(Objects::nonNull)
                    .map(id -> Long.valueOf(id.toString()))
                    .toList();
        } catch (RuntimeException e) {
            throw unavailable("의미 검색에 실패했습니다.", e);
        }
    }

    @Override
    public void index(Collection<Ebook> ebooks) {
        if (ebooks.isEmpty()) {
            return;
        }
        try {
            store().add(ebooks.stream().map(PgVectorEbookVectorClient::toDocument).toList());
        } catch (RuntimeException e) {
            throw unavailable("전자책 임베딩 저장에 실패했습니다.", e);
        }
    }

    @Override
    public void deleteAll() {
        try {
            // 전자책 ID는 1 이상이므로 모든 문서가 이 조건에 걸립니다.
            store().delete(new FilterExpressionBuilder().gte(EBOOK_ID, 0).build());
        } catch (RuntimeException e) {
            throw unavailable("저장된 임베딩을 지우지 못했습니다.", e);
        }
    }

    // 임베딩할 글. 제목과 저자도 넣어 "누가 쓴 어떤 책"인지가 벡터에 담기게 합니다.
    static Document toDocument(Ebook ebook) {
        String text = Stream.of(ebook.getTitle(), ebook.getAuthor(), ebook.getPublisher(), ebook.getDescription())
                .filter(value -> value != null && !value.isBlank())
                .collect(Collectors.joining("\n"));
        return new Document(documentId(ebook.getId()), text,
                Map.of(EBOOK_ID, ebook.getId(), STATUS, ebook.getStatus().name()));
    }

    static String documentId(Long ebookId) {
        return UUID.nameUUIDFromBytes(("ebook:" + ebookId).getBytes(StandardCharsets.UTF_8)).toString();
    }

    // 연결에 성공한 저장소만 기억합니다. 실패하면 다음 호출 때 다시 시도합니다.
    private VectorStore store() {
        VectorStore current = vectorStore;
        if (current == null) {
            synchronized (this) {
                current = vectorStore;
                if (current == null) {
                    current = vectorStoreFactory.get();
                    vectorStore = current;
                    log.info("vector store connected.");
                }
            }
        }
        return current;
    }

    // 예외 메시지에는 접속 주소가 들어갈 수 있어 종류만 남깁니다.
    private static SearchUnavailableException unavailable(String message, RuntimeException cause) {
        return new SearchUnavailableException(message + " (" + cause.getClass().getSimpleName() + ")", cause);
    }
}
