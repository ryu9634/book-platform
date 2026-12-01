package com.ryu.ebook.ebook.vector;

import com.ryu.ebook.ebook.domain.Ebook;
import com.ryu.ebook.ebook.domain.EbookStatus;
import com.ryu.ebook.ebook.search.SearchUnavailableException;
import java.util.Collection;
import java.util.List;
import java.util.Set;

// 의미 검색을 끈 환경(ebook.vector.enabled=false)용. 검색은 "쓸 수 없음"으로 답하고 색인 요청은 무시합니다.
public class DisabledEbookVectorClient implements EbookVectorClient {

    @Override
    public List<Long> searchSimilar(String query, Set<EbookStatus> statuses, int topK) {
        throw new SearchUnavailableException("의미 검색이 꺼져 있습니다.");
    }

    @Override
    public void index(Collection<Ebook> ebooks) {
    }

    @Override
    public void deleteAll() {
    }
}
