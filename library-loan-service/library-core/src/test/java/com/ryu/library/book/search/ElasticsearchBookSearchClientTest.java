package com.ryu.library.book.search;

import static org.assertj.core.api.Assertions.assertThat;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import com.ryu.library.book.domain.Book;
import com.ryu.library.support.ElasticsearchTestcontainersConfiguration;
import com.ryu.library.support.TestcontainersConfiguration;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.util.ReflectionTestUtils;

// 실제 Elasticsearch(Nori 플러그인 포함)에 색인하고 검색해, 한글 형태소 분석과 분류 필터, 가중치, 페이지 나누기를 확인합니다.
@Import({TestcontainersConfiguration.class, ElasticsearchTestcontainersConfiguration.class})
@SpringBootTest(properties = "library.search.enabled=true")
class ElasticsearchBookSearchClientTest {

    private static final Long IT = 10L;
    private static final Long NOVEL = 20L;

    @Autowired BookSearchClient searchClient;
    @Autowired ElasticsearchClient elasticsearchClient;
    @Autowired BookSearchProperties properties;

    // 매 테스트를 빈 색인에서 시작합니다.
    @BeforeEach
    void setUp() throws IOException {
        searchClient.recreateIndex();
        searchClient.index(List.of(
                book(1L, "자바의 정석", "남궁성", "도우출판", IT),
                book(2L, "이펙티브 자바", "조슈아 블로크", "인사이트", IT),
                book(3L, "파이썬 코딩의 기술", "브렛 슬라킨", "길벗", IT),
                book(4L, "소년이 온다", "한강", "창비", NOVEL),
                book(5L, "한강 산책", "자바 여행가", "여행출판", NOVEL)));
        refresh();
    }

    @Test
    @DisplayName("조사가 붙은 낱말도 형태소로 나눠 찾는다: '자바'로 '자바의 정석'을, '정석'으로도 찾는다")
    void search_형태소분석() {
        // when, then: 저자에 '자바'가 있는 5번도 나온다
        assertThat(search("자바", null).bookIds()).containsExactlyInAnyOrder(1L, 2L, 5L);
        assertThat(search("정석", null).bookIds()).containsExactly(1L);
        assertThat(search("자바를", IT).bookIds()).containsExactlyInAnyOrder(1L, 2L);
    }

    @Test
    @DisplayName("낱말이 제목과 저자에 나뉘어 있어도 모두 들어 있으면 찾고, 하나라도 없으면 찾지 않는다")
    void search_여러필드_모든낱말() {
        // when, then
        assertThat(search("조슈아 자바", null).bookIds()).containsExactly(2L);
        assertThat(search("조슈아 파이썬", null).bookIds()).isEmpty();
    }

    @Test
    @DisplayName("제목이 맞은 책이 저자만 맞은 책보다 위에 온다")
    void search_제목가중치() {
        // when: '자바'가 제목에 있는 1, 2번과 저자에만 있는 5번
        List<Long> ids = search("자바", null).bookIds();

        // then
        assertThat(ids).hasSize(3);
        assertThat(ids.get(2)).isEqualTo(5L);
    }

    @Test
    @DisplayName("분류로 거른다")
    void search_분류필터() {
        // when, then: '한강'은 4번의 저자, 5번의 제목에 있다(둘 다 소설)
        assertThat(search("한강", NOVEL).bookIds()).containsExactlyInAnyOrder(4L, 5L);
        assertThat(search("한강", IT).bookIds()).isEmpty();
        assertThat(search("자바", NOVEL).bookIds()).containsExactly(5L);
    }

    @Test
    @DisplayName("페이지를 나눠도 전체 일치 건수는 그대로이고, 페이지끼리 겹치지 않는다")
    void search_페이지나누기() {
        // when
        BookSearchResult first = searchClient.search("자바", null, 0, 2);
        BookSearchResult second = searchClient.search("자바", null, 2, 2);

        // then
        assertThat(first.totalHits()).isEqualTo(3);
        assertThat(first.bookIds()).hasSize(2);
        assertThat(second.bookIds()).hasSize(1).doesNotContainAnyElementsOf(first.bookIds());
    }

    @Test
    @DisplayName("같은 ID로 다시 색인하면 덮어쓴다: 제목이 바뀌면 예전 제목으로는 찾지 못한다")
    void index_같은ID_덮어쓰기() throws IOException {
        // when
        searchClient.index(List.of(book(1L, "스프링 입문", "남궁성", "도우출판", IT)));
        refresh();

        // then
        assertThat(search("정석", null).bookIds()).isEmpty();
        assertThat(search("스프링", null).bookIds()).containsExactly(1L);
    }

    @Test
    @DisplayName("색인이 이미 있으면 다시 만들지 않고, 다시 만들면 문서가 비워진다")
    void 색인_생성_재생성() throws IOException {
        // when, then
        assertThat(searchClient.createIndexIfMissing()).isFalse();
        searchClient.recreateIndex();
        refresh();
        assertThat(search("자바", null).totalHits()).isZero();
    }

    private BookSearchResult search(String keyword, Long categoryId) {
        return searchClient.search(keyword, categoryId, 0, 10);
    }

    // 색인한 문서는 보통 1초 뒤에 검색됩니다. 테스트에서는 기다리지 않고 바로 검색되게 합니다.
    private void refresh() throws IOException {
        elasticsearchClient.indices().refresh(request -> request.index(properties.index()));
    }

    private Book book(Long id, String title, String author, String publisher, Long categoryId) {
        Book book = Book.builder().title(title).author(author).publisher(publisher).categoryId(categoryId).build();
        ReflectionTestUtils.setField(book, "id", id);
        return book;
    }
}
