package com.ryu.library.admin.global.init;

import com.ryu.library.book.search.BookSearchIndexer;
import com.ryu.library.book.search.SearchUnavailableException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 관리자 앱이 시작할 때 검색 색인이 없으면 만들고 DB의 도서를 모두 색인합니다.
 * 처음 띄울 때나 검색 엔진의 데이터를 지운 뒤에 따로 손대지 않아도 검색이 되게 하기 위해서입니다.
 * 색인이 이미 있으면 아무것도 하지 않습니다. 관리자 앱에서만 실행해 두 앱이 동시에 색인을 만들지 않게 합니다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "library.search", name = "enabled", havingValue = "true")
public class SearchIndexInitializer implements ApplicationRunner {

    private final BookSearchIndexer searchIndexer;

    // 검색 엔진이 아직 뜨지 않았어도 앱은 시작합니다. 검색은 DB로 넘어가고, 관리자 화면에서 색인을 다시 만들 수 있습니다.
    @Override
    public void run(ApplicationArguments args) {
        try {
            searchIndexer.initializeIfMissing();
        } catch (SearchUnavailableException e) {
            log.warn("search index not initialized. search falls back to database. cause={}", e.getMessage());
        }
    }
}
