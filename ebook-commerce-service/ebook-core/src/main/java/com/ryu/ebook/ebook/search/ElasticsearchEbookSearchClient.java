package com.ryu.ebook.ebook.search;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.FieldValue;
import co.elastic.clients.elasticsearch._types.query_dsl.BoolQuery;
import co.elastic.clients.elasticsearch._types.query_dsl.Operator;
import co.elastic.clients.elasticsearch._types.query_dsl.TextQueryType;
import co.elastic.clients.elasticsearch.core.BulkResponse;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.elasticsearch.core.search.Hit;
import com.ryu.ebook.ebook.domain.Ebook;
import com.ryu.ebook.ebook.domain.EbookStatus;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;

/**
 * Elasticsearch로 전자책을 색인하고 검색합니다.
 * - 색인에는 검색에 필요한 필드만 넣습니다(제목, 저자, 출판사, 소개, 분류, 상태). 가격처럼 자주 바뀌는 값은 넣지 않고 DB에서 읽습니다.
 * - 한글 필드는 Nori 형태소 분석기로 나눕니다. "자바의 정석"이 "자바", "정석"으로 색인되어 "자바"로 찾을 수 있습니다.
 * - 색인 설정과 매핑은 search/ebook-index.json에 있습니다.
 */
@Slf4j
@RequiredArgsConstructor
public class ElasticsearchEbookSearchClient implements EbookSearchClient {

    private static final String INDEX_DEFINITION = "search/ebook-index.json";
    // 제목이 맞은 책을 가장 위에, 그다음 저자. ^숫자는 그 필드의 점수에 곱하는 가중치입니다.
    private static final List<String> BASIC_FIELDS = List.of("title^3", "author^2", "publisher");
    private static final List<String> FIELDS_WITH_DESCRIPTION = List.of("title^3", "author^2", "publisher", "description");

    private final ElasticsearchClient client;
    private final EbookSearchProperties properties;

    @Override
    public EbookSearchResult search(EbookSearchCondition condition, int from, int size) {
        try {
            // 문서 내용(_source)은 받지 않고 ID와 건수만 받습니다. 내용은 DB에서 읽기 때문입니다.
            SearchResponse<Void> response = client.search(search -> search
                    .index(properties.index())
                    .from(from)
                    .size(size)
                    .source(source -> source.fetch(false))
                    .trackTotalHits(total -> total.enabled(true))
                    .query(query -> query.bool(bool -> buildQuery(bool, condition))), Void.class);
            List<Long> ids = response.hits().hits().stream().map(Hit::id).map(Long::valueOf).toList();
            long total = response.hits().total() == null ? ids.size() : response.hits().total().value();
            return new EbookSearchResult(ids, total);
        } catch (IOException | ElasticsearchException e) {
            throw new SearchUnavailableException("전자책 검색에 실패했습니다.", e);
        }
    }

    // must: 검색어가 맞아야 하고 점수에 반영됩니다. filter: 맞아야 하지만 점수와 무관하고 결과가 캐시됩니다.
    private BoolQuery.Builder buildQuery(BoolQuery.Builder bool, EbookSearchCondition condition) {
        bool.must(must -> must.multiMatch(match -> match
                .query(condition.keyword())
                .fields(condition.includeDescription() ? FIELDS_WITH_DESCRIPTION : BASIC_FIELDS)
                // cross_fields: 낱말들이 여러 필드에 흩어져 있어도 됩니다. "조슈아 자바"가 저자와 제목에 나뉘어 맞습니다.
                .type(TextQueryType.CrossFields)
                .operator(condition.matchAllTerms() ? Operator.And : Operator.Or)));
        bool.filter(filter -> filter.terms(terms -> terms.field("status")
                .terms(values -> values.value(condition.statuses().stream().map(EbookStatus::name).map(FieldValue::of).toList()))));
        if (condition.categoryId() != null) {
            bool.filter(filter -> filter.term(term -> term.field("categoryId").value(condition.categoryId())));
        }
        return bool;
    }

    @Override
    public void index(Collection<Ebook> ebooks) {
        if (ebooks.isEmpty()) {
            return;
        }
        try {
            BulkResponse response = client.bulk(bulk -> {
                ebooks.forEach(ebook -> bulk.operations(operation -> operation.index(index -> index
                        .index(properties.index()).id(String.valueOf(ebook.getId())).document(toDocument(ebook)))));
                return bulk;
            });
            // bulk는 일부 문서만 실패해도 HTTP 200으로 답하므로 응답의 errors를 꼭 확인합니다.
            if (response.errors()) {
                String reason = response.items().stream().filter(item -> item.error() != null).findFirst()
                        .map(item -> item.error().reason()).orElse("unknown");
                throw new SearchUnavailableException("전자책 색인에 실패했습니다. " + reason);
            }
        } catch (IOException | ElasticsearchException e) {
            throw new SearchUnavailableException("전자책 색인에 실패했습니다.", e);
        }
    }

    @Override
    public boolean createIndexIfMissing() {
        try {
            if (client.indices().exists(request -> request.index(properties.index())).value()) {
                return false;
            }
            createIndex();
            return true;
        } catch (IOException | ElasticsearchException e) {
            throw new SearchUnavailableException("검색 색인을 확인하지 못했습니다.", e);
        }
    }

    @Override
    public void recreateIndex() {
        try {
            client.indices().delete(request -> request.index(properties.index()).ignoreUnavailable(true));
            createIndex();
        } catch (IOException | ElasticsearchException e) {
            throw new SearchUnavailableException("검색 색인을 다시 만들지 못했습니다.", e);
        }
    }

    private void createIndex() throws IOException {
        try (InputStream definition = new ClassPathResource(INDEX_DEFINITION).getInputStream()) {
            client.indices().create(request -> request.index(properties.index()).withJson(definition));
        }
        log.info("search index created. index={}", properties.index());
    }

    // 매핑이 "dynamic": "strict"라 여기 없는 필드를 넣으면 색인이 거부됩니다. 필드를 늘리려면 매핑을 먼저 고칩니다.
    private static Map<String, Object> toDocument(Ebook ebook) {
        Map<String, Object> document = new LinkedHashMap<>();
        document.put("title", ebook.getTitle());
        document.put("author", ebook.getAuthor());
        document.put("publisher", ebook.getPublisher());
        document.put("description", ebook.getDescription());
        document.put("categoryId", ebook.getCategoryId());
        document.put("status", ebook.getStatus().name());
        return document;
    }
}
