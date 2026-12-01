package com.ryu.library.user.book.service;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

import com.ryu.library.book.search.SearchUnavailableException;
import com.ryu.library.book.search.BookSearchResult;
import com.ryu.library.book.search.BookSearchClient;
import com.ryu.library.book.BookFixture;
import com.ryu.library.book.domain.Book;
import com.ryu.library.book.domain.BookCopyStatus;
import com.ryu.library.book.repository.BookCopyRepository;
import com.ryu.library.book.repository.BookRepository;
import com.ryu.library.category.repository.CategoryRepository;
import com.ryu.library.user.book.dto.BookSummaryResponse;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class BookQueryServiceTest {

    @Mock
    BookRepository bookRepository;

    @Mock
    BookCopyRepository bookCopyRepository;

    @Mock
    CategoryRepository categoryRepository;

    @Mock
    com.ryu.library.loan.repository.LoanRepository loanRepository;

    @Mock
    java.time.Clock clock;

    @Mock
    BookSearchClient bookSearchClient;

    @Mock
    com.ryu.library.global.metrics.LibraryMetrics metrics;

    @InjectMocks
    BookQueryService bookQueryService;

    private static BookCopyRepository.CopyCount row(Long bookId, BookCopyStatus status, long count) {
        return new BookCopyRepository.CopyCount() {
            public Long getBookId() { return bookId; }
            public BookCopyStatus getStatus() { return status; }
            public long getCount() { return count; }
        };
    }

    @Test
    @DisplayName("목록의 대출 가능 권 수와 소장 권 수를 한 번의 집계 결과로 채운다 (분실, 폐기는 소장에서 제외)")
    void search_권수집계_반영() {
        // given
        Book a = BookFixture.book("9780000000031", "A");
        Book b = BookFixture.book("9780000000032", "B");
        ReflectionTestUtils.setField(a, "id", 1L);
        ReflectionTestUtils.setField(b, "id", 2L);
        given(bookRepository.search(any(), any(), any())).willReturn(new PageImpl<>(List.of(a, b), PageRequest.of(0, 20), 2));
        given(bookCopyRepository.countByBookIdsGroupByStatus(anyCollection())).willReturn(List.of(
                row(1L, BookCopyStatus.AVAILABLE, 2), row(1L, BookCopyStatus.ON_LOAN, 1), row(1L, BookCopyStatus.LOST, 4),
                row(2L, BookCopyStatus.ON_LOAN, 1)));

        // when
        Page<BookSummaryResponse> page = bookQueryService.search("  ", null, PageRequest.of(0, 20));

        // then
        assertThat(page.getContent()).extracting(r -> r.availableCount() + "/" + r.holdingCount())
                .containsExactly("2/3", "0/1");
        assertThat(page.getContent().get(1).isAvailable()).isFalse();
    }

    @Test
    @DisplayName("검색어가 없으면 검색 엔진을 부르지 않고 DB에서 읽는다")
    void search_검색어없음_DB만() {
        // given
        given(bookRepository.search(any(), any(), any())).willReturn(Page.empty());

        // when
        bookQueryService.search(null, 3L, PageRequest.of(0, 20));

        // then
        verifyNoInteractions(bookSearchClient);
        verify(bookRepository).search(null, 3L, PageRequest.of(0, 20));
    }

    @Test
    @DisplayName("검색어가 있으면 검색 엔진이 준 순서와 건수를 그대로 쓰고, DB에 없는 ID는 뺀다")
    void search_검색엔진_순서유지() {
        // given: 엔진은 2, 9, 1 순서로 찾았는데 9번은 DB에 없다. 2쪽(21번째부터)
        Book a = BookFixture.book("9780000000041", "자바의 정석");
        Book b = BookFixture.book("9780000000042", "이펙티브 자바");
        ReflectionTestUtils.setField(a, "id", 1L);
        ReflectionTestUtils.setField(b, "id", 2L);
        given(bookSearchClient.search("자바", 3L, 20, 20)).willReturn(new BookSearchResult(List.of(2L, 9L, 1L), 43));
        given(bookRepository.findAllById(List.of(2L, 9L, 1L))).willReturn(List.of(a, b));

        // when
        Page<BookSummaryResponse> page = bookQueryService.search(" 자바 ", 3L, PageRequest.of(1, 20));

        // then
        assertThat(page.getContent()).extracting(BookSummaryResponse::title).containsExactly("이펙티브 자바", "자바의 정석");
        assertThat(page.getTotalElements()).isEqualTo(43);
        verify(bookRepository, never()).search(any(), any(), any());
    }

    @Test
    @DisplayName("검색 엔진을 쓸 수 없으면 DB의 LIKE 검색으로 넘어간다")
    void search_엔진장애_DB검색() {
        // given
        Book a = BookFixture.book("9780000000043", "자바의 정석");
        ReflectionTestUtils.setField(a, "id", 1L);
        given(bookSearchClient.search(any(), any(), anyInt(), anyInt())).willThrow(new SearchUnavailableException("연결 실패"));
        given(bookRepository.search(any(), any(), any())).willReturn(new PageImpl<>(List.of(a), PageRequest.of(0, 20), 1));

        // when
        Page<BookSummaryResponse> page = bookQueryService.search("자바", null, PageRequest.of(0, 20));

        // then
        assertThat(page.getContent()).extracting(BookSummaryResponse::title).containsExactly("자바의 정석");
        verify(bookRepository).search("자바", null, PageRequest.of(0, 20));
    }
}
