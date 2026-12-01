package com.ryu.ebook.ebook.vector;

import com.ryu.ebook.ebook.domain.Ebook;
import com.ryu.ebook.ebook.repository.EbookRepository;
import com.ryu.ebook.ebook.search.SearchUnavailableException;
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
 * DB의 전자책을 벡터 저장소에 반영합니다. DB가 기준이고 벡터는 따라가는 사본입니다.
 * 임베딩은 외부 모델을 부르는 일이라 트랜잭션 안에서 하지 않습니다. 모델이 느리면 DB 커넥션을 오래 붙잡기 때문입니다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EbookVectorIndexer {

    // 한 번에 임베딩할 전자책 수. 묶음 하나가 임베딩 모델 호출 한 번입니다.
    private static final int BATCH_SIZE = 50;

    private final EbookVectorClient vectorClient;
    private final EbookRepository ebookRepository;

    // 트랜잭션 안에서 부르면 커밋된 뒤에 임베딩합니다. 실패해도 DB 작업은 되돌리지 않고 로그만 남깁니다.
    public void indexAfterCommit(Ebook ebook) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    indexQuietly(ebook);
                }
            });
            return;
        }
        indexQuietly(ebook);
    }

    private void indexQuietly(Ebook ebook) {
        try {
            vectorClient.index(List.of(ebook));
        } catch (SearchUnavailableException e) {
            log.warn("ebook embedding failed. ebookId={}, cause={}", ebook.getId(), e.getMessage());
        }
    }

    // 저장된 벡터를 모두 지우고 DB의 전자책 전체를 다시 임베딩합니다. 임베딩 모델을 바꿨거나 DB와 어긋났을 때 씁니다.
    public long reindexAll() {
        vectorClient.deleteAll();
        long count = 0;
        int pageNumber = 0;
        Page<Ebook> page;
        do {
            page = ebookRepository.findAll(PageRequest.of(pageNumber++, BATCH_SIZE, Sort.by("id")));
            vectorClient.index(page.getContent());
            count += page.getNumberOfElements();
        } while (page.hasNext());
        log.info("ebook embeddings rebuilt. count={}", count);
        return count;
    }
}
