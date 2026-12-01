package com.ryu.library.user.book.service;

import com.ryu.library.global.metrics.LibraryMetrics;
import org.springframework.data.domain.PageImpl;
import lombok.extern.slf4j.Slf4j;
import java.util.function.Function;
import java.util.Objects;
import com.ryu.library.book.search.SearchUnavailableException;
import com.ryu.library.book.search.BookSearchResult;
import com.ryu.library.book.search.BookSearchClient;
import com.ryu.library.book.domain.Book;
import com.ryu.library.book.domain.BookCopyStatus;
import com.ryu.library.book.repository.BookCopyRepository;
import com.ryu.library.book.repository.BookRepository;
import com.ryu.library.category.domain.Category;
import com.ryu.library.category.repository.CategoryRepository;
import com.ryu.library.global.exception.BusinessException;
import com.ryu.library.global.exception.ErrorCode;
import com.ryu.library.loan.repository.LoanRepository;
import com.ryu.library.loan.repository.PopularBookView;
import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.data.domain.PageRequest;
import com.ryu.library.user.book.dto.BookDetailResponse;
import com.ryu.library.user.book.dto.BookSummaryResponse;
import com.ryu.library.user.book.dto.CategoryOption;
import com.ryu.library.user.book.dto.CopyCounts;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BookQueryService {

    private final BookRepository bookRepository;
    private final BookCopyRepository bookCopyRepository;
    private final CategoryRepository categoryRepository;
    private final LoanRepository loanRepository;
    private final BookSearchClient bookSearchClient;
    private final LibraryMetrics metrics;
    private final Clock clock;

    private static final int POPULAR_DAYS = 90;
    private static final int POPULAR_MAX = 20;

    /**
     * 도서 목록과 검색.
     * 검색어가 있으면 검색 엔진(Elasticsearch)이 일치하는 도서의 ID를 관련도순으로 찾고, 내용은 DB에서 읽습니다.
     * 소장 권수와 대출 가능 여부는 대출·반납 때마다 바뀌므로 색인에 두지 않고 항상 DB에서 집계합니다.
     * 검색 엔진을 쓸 수 없으면 DB의 LIKE 검색으로 넘어갑니다(검색 품질은 떨어지지만 화면은 뜹니다).
     * 도서 목록 1번 + 권 수 집계 1번 + 분류 1번. 도서 수만큼 쿼리가 늘지 않습니다(N+1 방지).
     */
    public Page<BookSummaryResponse> search(String keyword, Long categoryId, Pageable pageable) {
        String normalized = keyword == null || keyword.isBlank() ? null : keyword.trim();
        return toSummaries(findPage(normalized, categoryId, pageable));
    }

    private Page<Book> findPage(String keyword, Long categoryId, Pageable pageable) {
        if (keyword != null) {
            try {
                // 페이지 나누기도 검색 엔진이 합니다. 그 페이지의 ID만 DB에서 읽어 같은 순서로 놓습니다.
                BookSearchResult result = bookSearchClient.search(keyword, categoryId, (int) pageable.getOffset(),
                        pageable.getPageSize());
                return new PageImpl<>(loadInOrder(result.bookIds()), pageable, result.totalHits());
            } catch (SearchUnavailableException e) {
                metrics.searchFallback();
                log.warn("search engine unavailable. fallback to database. cause={}", e.getMessage());
            }
        }
        return bookRepository.search(keyword, categoryId, pageable);
    }

    // 검색 엔진이 준 순서를 유지합니다. 색인에는 있지만 DB에 없는 ID는 빠집니다.
    private List<Book> loadInOrder(List<Long> ids) {
        Map<Long, Book> byId = bookRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(Book::getId, Function.identity()));
        return ids.stream().map(byId::get).filter(Objects::nonNull).toList();
    }

    public List<BookSummaryResponse> newArrivals() {
        List<Book> books = bookRepository.findTop8ByOrderByIdDesc();
        Map<Long, CopyCounts> counts = copyCounts(books);
        Map<Long, String> categoryNames = categoryNames();
        return books.stream()
                .map(book -> BookSummaryResponse.of(book, categoryNames.get(book.getCategoryId()),
                        counts.getOrDefault(book.getId(), CopyCounts.NONE)))
                .toList();
    }

    // 최근 90일 대출 수 순위. ebook 서비스가 "도서관 인기 도서를 전자책으로" 추천에 씁니다.
    public List<PopularBookView> popular(int limit) {
        int size = Math.min(Math.max(limit, 1), POPULAR_MAX);
        return loanRepository.findPopular(LocalDateTime.now(clock).minusDays(POPULAR_DAYS), PageRequest.of(0, size));
    }

    public BookDetailResponse getBook(Long bookId) {
        Book book = bookRepository.findById(bookId)
                .orElseThrow(() -> new BusinessException(ErrorCode.BOOK_NOT_FOUND));
        return BookDetailResponse.of(book, categoryNames().get(book.getCategoryId()),
                bookCopyRepository.findByBookIdOrderByIdAsc(bookId));
    }

    public List<CategoryOption> categoryOptions() {
        return categoryRepository.findAllByOrderBySortOrderAsc().stream().map(CategoryOption::from).toList();
    }

    private Page<BookSummaryResponse> toSummaries(Page<Book> books) {
        Map<Long, CopyCounts> counts = copyCounts(books.getContent());
        Map<Long, String> categoryNames = categoryNames();
        return books.map(book -> BookSummaryResponse.of(book, categoryNames.get(book.getCategoryId()),
                counts.getOrDefault(book.getId(), CopyCounts.NONE)));
    }

    private Map<Long, CopyCounts> copyCounts(List<Book> books) {
        if (books.isEmpty()) {
            return Map.of();
        }
        Map<Long, Map<BookCopyStatus, Long>> byBook = new HashMap<>();
        bookCopyRepository.countByBookIdsGroupByStatus(books.stream().map(Book::getId).toList())
                .forEach(row -> byBook.computeIfAbsent(row.getBookId(), id -> new EnumMap<>(BookCopyStatus.class))
                        .put(row.getStatus(), row.getCount()));
        return byBook.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> CopyCounts.from(entry.getValue())));
    }

    private Map<Long, String> categoryNames() {
        return categoryRepository.findAll().stream()
                .collect(Collectors.toMap(Category::getId, Category::getName, (a, b) -> a));
    }
}
