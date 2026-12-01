package com.ryu.library.book.search;

import com.ryu.library.book.domain.Book;
import com.ryu.library.book.repository.BookRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * DB의 도서를 검색 색인에 반영합니다. DB가 기준이고 색인은 DB를 따라가는 사본입니다.
 * 색인이 실패해도 DB 작업은 되돌리지 않습니다. 검색에 늦게 반영될 뿐이고, 전체 재색인으로 언제든 맞출 수 있습니다.
 * (ebook 서비스는 이 부분을 아웃박스와 Kafka로 바꿔 실패한 색인을 다시 시도합니다. 도서관 서비스는 단순한 방식으로 둡니다.)
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BookSearchIndexer {

    private static final int BATCH_SIZE = 200;

    private final BookSearchClient searchClient;
    private final BookRepository bookRepository;

    /**
     * 도서 한 권을 색인합니다. 트랜잭션 안에서 부르면 커밋된 뒤에 색인합니다.
     * 커밋 전에 색인하면 DB는 롤백됐는데 검색에는 나오는 일이 생길 수 있습니다.
     */
    public void indexAfterCommit(Book book) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    indexQuietly(book);
                }
            });
            return;
        }
        indexQuietly(book);
    }

    private void indexQuietly(Book book) {
        try {
            searchClient.index(List.of(book));
        } catch (SearchUnavailableException e) {
            log.warn("book index failed. bookId={}, cause={}", book.getId(), e.getMessage());
        }
    }

    // 색인이 없을 때만 만들고 전체를 색인합니다. 앱이 시작할 때 부릅니다. 색인이 이미 있으면 아무것도 하지 않습니다.
    public void initializeIfMissing() {
        if (searchClient.createIndexIfMissing()) {
            log.info("search index reindexed on startup. count={}", indexAll());
        }
    }

    // 색인을 지우고 처음부터 다시 만듭니다. 분석기나 매핑을 바꿨거나 색인이 DB와 어긋났을 때 씁니다.
    public long reindexAll() {
        searchClient.recreateIndex();
        long count = indexAll();
        log.info("search index rebuilt. count={}", count);
        return count;
    }

    // 한꺼번에 읽지 않고 ID 순서로 나눠 읽어 bulk로 보냅니다.
    private long indexAll() {
        long count = 0;
        int pageNumber = 0;
        Page<Book> page;
        do {
            page = bookRepository.findAll(PageRequest.of(pageNumber++, BATCH_SIZE, Sort.by("id")));
            searchClient.index(page.getContent());
            count += page.getNumberOfElements();
        } while (page.hasNext());
        return count;
    }
}
