package com.ryu.ebook.ebook.vector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.ryu.ebook.ebook.EbookFixture;
import com.ryu.ebook.ebook.domain.Ebook;
import com.ryu.ebook.ebook.domain.EbookStatus;
import com.ryu.ebook.ebook.repository.EbookRepository;
import com.ryu.ebook.ebook.search.SearchUnavailableException;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.ai.document.Document;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class EbookVectorIndexerTest {

    private final EbookVectorClient vectorClient = mock(EbookVectorClient.class);
    private final EbookRepository ebookRepository = mock(EbookRepository.class);
    private final EbookVectorIndexer indexer = new EbookVectorIndexer(vectorClient, ebookRepository);
    private final Ebook ebook = EbookFixture.ebook("9780000000701", "쉬어도 괜찮아", 10000, 9000);

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("트랜잭션 안에서는 커밋된 뒤에 임베딩한다. 모델 호출이 트랜잭션 안에서 일어나지 않는다")
    void indexAfterCommit_커밋후임베딩() {
        // given
        TransactionSynchronizationManager.initSynchronization();

        // when
        indexer.indexAfterCommit(ebook);

        // then
        verify(vectorClient, never()).index(anyCollection());
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        verify(vectorClient).index(List.of(ebook));
    }

    @Test
    @DisplayName("임베딩이 실패해도 예외를 던지지 않는다. DB 작업은 이미 끝났기 때문이다")
    void indexAfterCommit_실패_예외없음() {
        // given
        willThrow(new SearchUnavailableException("모델 연결 실패")).given(vectorClient).index(anyCollection());

        // when, then: 예외가 나오지 않는다
        indexer.indexAfterCommit(ebook);
    }

    @Test
    @DisplayName("전체 재색인은 저장된 벡터를 먼저 지우고 DB의 전자책을 묶음으로 나눠 끝까지 보낸다")
    void reindexAll_지우고_묶음으로() {
        // given: 50권 묶음 하나와 남은 1권
        List<Ebook> batch = java.util.Collections.nCopies(50, ebook);
        given(ebookRepository.findAll(any(Pageable.class))).willAnswer(invocation -> {
            Pageable pageable = invocation.getArgument(0);
            return new PageImpl<>(pageable.getPageNumber() == 0 ? batch : List.of(ebook), pageable, 51);
        });

        // when
        long count = indexer.reindexAll();

        // then
        assertThat(count).isEqualTo(51);
        InOrder order = inOrder(vectorClient);
        order.verify(vectorClient).deleteAll();
        order.verify(vectorClient).index(batch);
        order.verify(vectorClient).index(List.of(ebook));
    }

    @Test
    @DisplayName("문서는 제목·저자·출판사·소개를 합친 글이고, ID는 전자책마다 고정이라 다시 색인하면 덮어쓴다")
    void toDocument_내용_고정ID() {
        // given
        Ebook book = Ebook.builder().title("쉬어도 괜찮아").author("이위로").description("번아웃에 지친 사람에게")
                .price(10000).salePrice(9000).build();
        ReflectionTestUtils.setField(book, "id", 5L);

        // when
        Document document = PgVectorEbookVectorClient.toDocument(book);

        // then: 출판사가 없으면 빈 줄 없이 건너뛴다
        assertThat(document.getText()).isEqualTo("쉬어도 괜찮아\n이위로\n번아웃에 지친 사람에게");
        assertThat(document.getMetadata()).containsEntry("ebookId", 5L).containsEntry("status", EbookStatus.ON_SALE.name());
        assertThat(document.getId()).isEqualTo(PgVectorEbookVectorClient.documentId(5L))
                .isNotEqualTo(PgVectorEbookVectorClient.documentId(6L));
    }
}
