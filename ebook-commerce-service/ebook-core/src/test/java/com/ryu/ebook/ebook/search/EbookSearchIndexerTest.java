package com.ryu.ebook.ebook.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.ryu.ebook.ebook.EbookFixture;
import com.ryu.ebook.ebook.domain.Ebook;
import com.ryu.ebook.ebook.repository.EbookRepository;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class EbookSearchIndexerTest {

    private final EbookSearchClient searchClient = mock(EbookSearchClient.class);
    private final EbookRepository ebookRepository = mock(EbookRepository.class);
    private final EbookSearchIndexer indexer = new EbookSearchIndexer(searchClient, ebookRepository);
    private final Ebook ebook = EbookFixture.ebook("9780000000601", "자바의 정석", 10000, 9000);

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("트랜잭션 안에서는 커밋된 뒤에 색인하고, 롤백되면 색인하지 않는다")
    void indexAfterCommit_커밋후색인() {
        // given
        TransactionSynchronizationManager.initSynchronization();

        // when
        indexer.indexAfterCommit(ebook);

        // then
        verify(searchClient, never()).index(anyCollection());
        List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
        synchronizations.forEach(s -> s.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
        verify(searchClient, never()).index(anyCollection());
        synchronizations.forEach(TransactionSynchronization::afterCommit);
        verify(searchClient).index(List.of(ebook));
    }

    @Test
    @DisplayName("색인이 실패해도 예외를 던지지 않는다. DB 작업은 이미 끝났기 때문이다")
    void indexAfterCommit_색인실패_예외없음() {
        // given
        willThrow(new SearchUnavailableException("연결 실패")).given(searchClient).index(anyCollection());

        // when, then: 예외가 나오지 않는다
        indexer.indexAfterCommit(ebook);
    }

    @Test
    @DisplayName("시작할 때 색인이 이미 있으면 아무것도 하지 않고, 없으면 만들고 전체를 색인한다")
    void initializeIfMissing_없을때만() {
        // given: 첫 번째는 이미 있음, 두 번째는 새로 만듦
        given(searchClient.createIndexIfMissing()).willReturn(false, true);
        given(ebookRepository.findAll(any(Pageable.class))).willReturn(new PageImpl<>(List.of(ebook)));

        // when
        indexer.initializeIfMissing();

        // then
        verify(ebookRepository, never()).findAll(any(Pageable.class));

        // when
        indexer.initializeIfMissing();

        // then
        verify(searchClient).index(List.of(ebook));
    }

    @Test
    @DisplayName("전체 재색인은 색인을 다시 만든 뒤 DB의 전자책을 묶음으로 나눠 끝까지 보낸다")
    void reindexAll_묶음으로끝까지() {
        // given: 200권씩 3묶음(마지막은 1권)
        List<Ebook> batch = java.util.Collections.nCopies(200, ebook);
        given(ebookRepository.findAll(any(Pageable.class))).willAnswer(invocation -> {
            Pageable pageable = invocation.getArgument(0);
            List<Ebook> content = pageable.getPageNumber() < 2 ? batch : List.of(ebook);
            return new PageImpl<>(content, pageable, 401);
        });

        // when
        long count = indexer.reindexAll();

        // then
        assertThat(count).isEqualTo(401);
        InOrder order = inOrder(searchClient);
        order.verify(searchClient).recreateIndex();
        order.verify(searchClient, times(2)).index(batch);
        order.verify(searchClient).index(List.of(ebook));
        verify(ebookRepository, times(3)).findAll(any(Pageable.class));
        verify(ebookRepository).findAll(PageRequest.of(0, 200, org.springframework.data.domain.Sort.by("id")));
    }
}
