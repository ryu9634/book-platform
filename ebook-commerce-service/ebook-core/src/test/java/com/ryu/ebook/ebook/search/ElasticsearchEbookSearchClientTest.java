package com.ryu.ebook.ebook.search;

import static org.assertj.core.api.Assertions.assertThat;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import com.ryu.ebook.ebook.domain.Ebook;
import com.ryu.ebook.ebook.domain.EbookStatus;
import com.ryu.ebook.support.ElasticsearchTestcontainersConfiguration;
import com.ryu.ebook.support.TestcontainersConfiguration;
import java.io.IOException;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.util.ReflectionTestUtils;

// 실제 Elasticsearch(Nori 플러그인 포함)에 색인하고 검색해, 한글 형태소 분석과 필터, 가중치, 페이지 나누기를 확인합니다.
@Import({TestcontainersConfiguration.class, ElasticsearchTestcontainersConfiguration.class})
@SpringBootTest(properties = "ebook.search.enabled=true")
class ElasticsearchEbookSearchClientTest {

    private static final Set<EbookStatus> VISIBLE = EnumSet.of(EbookStatus.ON_SALE, EbookStatus.STOP_SALE);
    private static final Long IT = 10L;
    private static final Long ESSAY = 20L;

    @Autowired EbookSearchClient searchClient;
    @Autowired ElasticsearchClient elasticsearchClient;
    @Autowired EbookSearchProperties properties;

    // 매 테스트를 빈 색인에서 시작합니다.
    @BeforeEach
    void setUp() throws IOException {
        searchClient.recreateIndex();
        Ebook hidden = ebook(4L, "숨겨 둔 자바 입문", "김숨김", "비공개출판", "아직 공개하지 않은 책", IT);
        hidden.changeStatus(EbookStatus.HIDDEN);
        searchClient.index(List.of(
                ebook(1L, "자바의 정석", "남궁성", "도우출판", "기초부터 객체지향까지 다루는 입문서", IT),
                ebook(2L, "이펙티브 자바", "조슈아 블로크", "인사이트", "더 나은 코드를 쓰는 아흔 가지 방법", IT),
                ebook(3L, "파이썬 코딩의 기술", "브렛 슬라킨", "길벗", "자바 개발자도 읽기 좋은 파이썬 안내서", IT),
                hidden,
                ebook(5L, "쉬어도 괜찮아", "이위로", "달출판", "번아웃에 지친 사람에게 건네는 위로", ESSAY)));
        refresh();
    }

    @Test
    @DisplayName("조사가 붙은 낱말도 형태소로 나눠 찾는다: '자바'로 '자바의 정석'을, '정석'으로도 찾는다")
    void search_형태소분석() {
        // when, then: 소개 글에만 '자바'가 있는 3번은 제목·저자·출판사 검색에 나오지 않는다
        assertThat(search("자바", null, VISIBLE, false, true).ebookIds()).containsExactlyInAnyOrder(1L, 2L);
        assertThat(search("정석", null, VISIBLE, false, true).ebookIds()).containsExactly(1L);
        assertThat(search("자바를", null, VISIBLE, false, true).ebookIds()).containsExactlyInAnyOrder(1L, 2L);
    }

    @Test
    @DisplayName("낱말이 제목과 저자에 나뉘어 있어도 모두 들어 있으면 찾고, 하나라도 없으면 찾지 않는다")
    void search_여러필드_모든낱말() {
        // when, then
        assertThat(search("조슈아 자바", null, VISIBLE, false, true).ebookIds()).containsExactly(2L);
        assertThat(search("조슈아 파이썬", null, VISIBLE, false, true).ebookIds()).isEmpty();
    }

    @Test
    @DisplayName("소개 글 검색을 켜면 소개 글에만 있는 낱말로도 찾고, 제목이 맞은 책이 소개 글만 맞은 책보다 위에 온다")
    void search_소개글_가중치() {
        // when
        List<Long> ids = search("자바", null, VISIBLE, true, true).ebookIds();

        // then
        assertThat(ids).containsExactlyInAnyOrder(1L, 2L, 3L);
        assertThat(ids.get(2)).isEqualTo(3L);
    }

    @Test
    @DisplayName("낱말 하나만 맞아도 되는 검색은 일부만 맞은 책도 찾는다")
    void search_일부낱말() {
        // when, then: '번아웃'은 5번 소개 글에만, '파이썬'은 3번에만 있다
        assertThat(search("번아웃 파이썬", null, VISIBLE, true, false).ebookIds()).containsExactlyInAnyOrder(3L, 5L);
        assertThat(search("번아웃 파이썬", null, VISIBLE, true, true).ebookIds()).isEmpty();
    }

    @Test
    @DisplayName("상태와 분류로 거른다: 숨긴 책은 보이는 상태만 찾으면 나오지 않는다")
    void search_상태_분류필터() {
        // when, then
        assertThat(search("자바 입문", null, VISIBLE, false, true).ebookIds()).isEmpty();
        assertThat(search("자바 입문", null, EnumSet.allOf(EbookStatus.class), false, true).ebookIds()).containsExactly(4L);
        assertThat(search("자바", ESSAY, VISIBLE, true, true).ebookIds()).isEmpty();
        // 검색어는 형태소 분석이 문맥에 따라 갈리지 않는 낱말을 씁니다. "위로"처럼 "위 + 로(조사)"로도 읽히는 낱말은
        // 문장 속과 단독 검색어가 다르게 나뉠 수 있어, 필터를 확인하는 테스트에는 맞지 않습니다.
        assertThat(search("번아웃", ESSAY, VISIBLE, true, true).ebookIds()).containsExactly(5L);
        assertThat(search("번아웃", IT, VISIBLE, true, true).ebookIds()).isEmpty();
    }

    @Test
    @DisplayName("페이지를 나눠도 전체 일치 건수는 그대로이고, 페이지끼리 겹치지 않는다")
    void search_페이지나누기() {
        // given
        EbookSearchCondition condition = new EbookSearchCondition("자바", null, VISIBLE, true, true);

        // when
        EbookSearchResult first = searchClient.search(condition, 0, 2);
        EbookSearchResult second = searchClient.search(condition, 2, 2);

        // then
        assertThat(first.totalHits()).isEqualTo(3);
        assertThat(first.ebookIds()).hasSize(2);
        assertThat(second.ebookIds()).hasSize(1).doesNotContainAnyElementsOf(first.ebookIds());
    }

    @Test
    @DisplayName("같은 ID로 다시 색인하면 덮어쓴다: 숨김으로 바뀐 책은 검색에서 빠진다")
    void index_같은ID_덮어쓰기() throws IOException {
        // given
        Ebook changed = ebook(1L, "자바의 정석", "남궁성", "도우출판", "기초부터 객체지향까지 다루는 입문서", IT);
        changed.changeStatus(EbookStatus.HIDDEN);

        // when
        searchClient.index(List.of(changed));
        refresh();

        // then
        assertThat(search("정석", null, VISIBLE, false, true).ebookIds()).isEmpty();
        assertThat(search("정석", null, EnumSet.allOf(EbookStatus.class), false, true).totalHits()).isEqualTo(1);
    }

    @Test
    @DisplayName("색인이 이미 있으면 다시 만들지 않고, 다시 만들면 문서가 비워진다")
    void 색인_생성_재생성() throws IOException {
        // when, then
        assertThat(searchClient.createIndexIfMissing()).isFalse();
        searchClient.recreateIndex();
        refresh();
        assertThat(search("자바", null, VISIBLE, true, true).totalHits()).isZero();
    }

    private EbookSearchResult search(String keyword, Long categoryId, Set<EbookStatus> statuses, boolean includeDescription,
            boolean matchAllTerms) {
        return searchClient.search(new EbookSearchCondition(keyword, categoryId, statuses, includeDescription, matchAllTerms),
                0, 10);
    }

    // 색인한 문서는 보통 1초 뒤에 검색됩니다. 테스트에서는 기다리지 않고 바로 검색되게 합니다.
    private void refresh() throws IOException {
        elasticsearchClient.indices().refresh(request -> request.index(properties.index()));
    }

    private Ebook ebook(Long id, String title, String author, String publisher, String description, Long categoryId) {
        Ebook ebook = Ebook.builder().title(title).author(author).publisher(publisher).description(description)
                .categoryId(categoryId).price(10000).salePrice(9000).build();
        ReflectionTestUtils.setField(ebook, "id", id);
        return ebook;
    }
}
