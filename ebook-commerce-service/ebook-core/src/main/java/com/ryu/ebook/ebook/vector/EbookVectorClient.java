package com.ryu.ebook.ebook.vector;

import com.ryu.ebook.ebook.domain.Ebook;
import com.ryu.ebook.ebook.domain.EbookStatus;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * 의미 검색 연동 지점. 낱말이 겹치지 않아도 뜻이 가까운 전자책을 찾습니다.
 * 서비스는 이 인터페이스만 알고, 구현(pgvector + 임베딩 모델)은 바꿀 수 있습니다.
 * 모든 메서드는 벡터 저장소나 임베딩 모델을 쓸 수 없으면 SearchUnavailableException을 던집니다.
 */
public interface EbookVectorClient {

    // 질문과 뜻이 가까운 순으로 전자책 ID를 최대 topK개 돌려줍니다. 내용은 DB에서 다시 읽습니다.
    List<Long> searchSimilar(String query, Set<EbookStatus> statuses, int topK);

    // 전자책을 임베딩해 저장합니다. 같은 전자책이 이미 있으면 덮어씁니다.
    void index(Collection<Ebook> ebooks);

    // 저장된 벡터를 모두 지웁니다. 전체 재색인 전에 부릅니다.
    void deleteAll();
}
