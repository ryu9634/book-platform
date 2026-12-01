package com.ryu.library.book.search;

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

import com.ryu.library.book.BookFixture;
import com.ryu.library.book.domain.Book;
import com.ryu.library.book.repository.BookRepository;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class BookSearchIndexerTest {

    private final BookSearchClient searchClient = mock(BookSearchClient.class);
    private final BookRepository bookRepository = mock(BookRepository.class);
    private final BookSearchIndexer indexer = new BookSearchIndexer(searchClient, bookRepository);
    private final Book book = BookFixture.book("9780000000051", "자바의 정석");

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
        indexer.indexAfterCommit(book);

        // then
        verify(searchClient, never()).index(anyCollection());
        List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
        synchronizations.forEach(s -> s.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
        verify(searchClient, never()).index(anyCollection());
        synchronizations.forEach(TransactionSynchronization::afterCommit);
        verify(searchClient).index(List.of(book));
    }

    @Test
    @DisplayName("색인이 실패해도 예외를 던지지 않는다. DB 작업은 이미 끝났기 때문이다")
    void indexAfterCommit_색인실패_예외없음() {
        // given
        willThrow(new SearchUnavailableException("연결 실패")).given(searchClient).index(anyCollection());

        // when, then: 예외가 나오지 않는다
        indexer.indexAfterCommit(book);
    }

    @Test
    @DisplayName("시작할 때 색인이 이미 있으면 아무것도 하지 않고, 없으면 만들고 전체를 색인한다")
    void initializeIfMissing_없을때만() {
        // given: 첫 번째는 이미 있음, 두 번째는 새로 만듦
        given(searchClient.createIndexIfMissing()).willReturn(false, true);
        given(bookRepository.findAll(any(Pageable.class))).willReturn(new PageImpl<>(List.of(book)));

        // when
        indexer.initializeIfMissing();

        // then
        verify(bookRepository, never()).findAll(any(Pageable.class));

        // when
        indexer.initializeIfMissing();

        // then
        verify(searchClient).index(List.of(book));
    }

    @Test
    @DisplayName("전체 재색인은 색인을 다시 만든 뒤 DB의 도서를 묶음으로 나눠 끝까지 보낸다")
    void reindexAll_묶음으로끝까지() {
        // given: 200권 묶음 하나와 남은 1권
        List<Book> batch = java.util.Collections.nCopies(200, book);
        given(bookRepository.findAll(any(Pageable.class))).willAnswer(invocation -> {
            Pageable pageable = invocation.getArgument(0);
            return new PageImpl<>(pageable.getPageNumber() == 0 ? batch : List.of(book), pageable, 201);
        });

        // when
        long count = indexer.reindexAll();

        // then
        assertThat(count).isEqualTo(201);
        InOrder order = inOrder(searchClient);
        order.verify(searchClient).recreateIndex();
        order.verify(searchClient).index(batch);
        order.verify(searchClient).index(List.of(book));
        verify(bookRepository, times(2)).findAll(any(Pageable.class));
    }
}
