package com.ryu.ebook.admin.event;

import com.ryu.ebook.ebook.domain.Ebook;
import com.ryu.ebook.ebook.search.EbookSearchIndexer;
import com.ryu.ebook.ebook.vector.EbookVectorIndexer;
import lombok.RequiredArgsConstructor;

/**
 * Kafka 없이 동작하는 환경(ebook.event.enabled=false)용. 커밋된 뒤 이 요청 안에서 바로 색인합니다.
 * 색인이 실패하면 로그만 남고 다시 시도하지 않습니다. 이 약점 때문에 기본은 아웃박스 방식입니다.
 */
@RequiredArgsConstructor
public class DirectEbookChangeNotifier implements EbookChangeNotifier {

    private final EbookSearchIndexer searchIndexer;
    private final EbookVectorIndexer vectorIndexer;

    @Override
    public void changed(Ebook ebook) {
        searchIndexer.indexAfterCommit(ebook);
        vectorIndexer.indexAfterCommit(ebook);
    }
}
