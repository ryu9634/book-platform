package com.ryu.ebook.ebook.search;

import com.ryu.ebook.ebook.domain.Ebook;
import java.util.Collection;

// 검색 엔진을 끈 환경(ebook.search.enabled=false)용. 검색은 "쓸 수 없음"으로 답해 DB 검색으로 넘어가게 하고, 색인 요청은 무시합니다.
public class DisabledEbookSearchClient implements EbookSearchClient {

    @Override
    public EbookSearchResult search(EbookSearchCondition condition, int from, int size) {
        throw new SearchUnavailableException("검색 엔진이 꺼져 있습니다.");
    }

    @Override
    public void index(Collection<Ebook> ebooks) {
    }

    @Override
    public boolean createIndexIfMissing() {
        return false;
    }

    @Override
    public void recreateIndex() {
    }
}
