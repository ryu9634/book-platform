package com.ryu.ebook.user.ebook.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.util.EnumSet;
import java.util.List;
import org.springframework.data.domain.PageImpl;
import org.springframework.test.util.ReflectionTestUtils;
import com.ryu.ebook.user.ebook.dto.EbookSummaryResponse;
import com.ryu.ebook.ebook.search.SearchUnavailableException;
import com.ryu.ebook.ebook.search.EbookSearchResult;
import com.ryu.ebook.ebook.search.EbookSearchProperties;
import com.ryu.ebook.ebook.search.EbookSearchCondition;
import com.ryu.ebook.ebook.search.EbookSearchClient;
import com.ryu.ebook.ebook.vector.EbookVectorClient;
import com.ryu.ebook.global.metrics.ShopMetrics;
import com.ryu.ebook.ebook.EbookFixture;
import com.ryu.ebook.ebook.domain.Ebook;
import com.ryu.ebook.ebook.domain.EbookStatus;
import com.ryu.ebook.ebook.repository.EbookRepository;
import com.ryu.ebook.global.exception.ErrorCode;
import com.ryu.ebook.user.ebook.dto.EbookSort;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

class EbookQueryServiceTest {

    private final EbookRepository ebookRepository = mock(EbookRepository.class);
    private final EbookSearchClient searchClient = mock(EbookSearchClient.class);
    private final EbookVectorClient vectorClient = mock(EbookVectorClient.class);
    private final ShopMetrics metrics = mock(ShopMetrics.class);
    private final EbookQueryService service = new EbookQueryService(ebookRepository, mock(CategoryCacheService.class),
            mock(com.ryu.ebook.bookshelf.repository.BookshelfRepository.class), mock(com.ryu.ebook.cart.repository.CartRepository.class),
            searchClient, new EbookSearchProperties(true, "ebook", 1000), vectorClient, metrics);

    @Test
    @DisplayName("정렬 값을 정해진 정렬로 바꿔 조회한다")
    void search_정렬변환() {
        given(ebookRepository.search(anyCollection(), any(), any(), any())).willReturn(Page.empty());

        service.search(null, null, EbookSort.PRICE_ASC, PageRequest.of(0, 20));

        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(ebookRepository).search(anyCollection(), any(), any(), captor.capture());
        assertThat(captor.getValue().getSort().getOrderFor("salePrice").isAscending()).isTrue();
    }

    @Test
    @DisplayName("숨긴 전자책 상세는 없는 것과 똑같이 E001로 답한다")
    void getEbook_숨김_E001() {
        Ebook hidden = EbookFixture.ebook("9780000000001", "제목", 10000, 9000);
        hidden.changeStatus(EbookStatus.HIDDEN);
        given(ebookRepository.findById(1L)).willReturn(Optional.of(hidden));

        assertThatThrownBy(() -> service.getEbook(1L)).extracting("errorCode").isEqualTo(ErrorCode.EBOOK_NOT_FOUND);
    }

    @Test
    @DisplayName("검색어가 없으면 검색 엔진을 부르지 않고 DB에서 읽는다")
    void search_검색어없음_DB만() {
        // given
        given(ebookRepository.search(anyCollection(), any(), any(), any())).willReturn(Page.empty());

        // when
        service.search(" ", null, null, PageRequest.of(0, 20));

        // then: 정렬을 고르지 않았고 검색어가 없으면 인기순
        verifyNoInteractions(searchClient);
        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(ebookRepository).search(anyCollection(), isNull(), any(), captor.capture());
        assertThat(captor.getValue().getSort().getOrderFor("salesCount").isDescending()).isTrue();
    }

    @Test
    @DisplayName("관련도순 검색은 검색 엔진이 준 순서와 건수를 그대로 쓰고, 그 사이 숨겨진 책은 뺀다")
    void search_관련도순_엔진순서유지() {
        // given: 엔진은 3, 1, 2 순서로 찾았는데 2번은 그 사이 숨김으로 바뀌었다
        Ebook first = ebook(1L, "자바의 정석");
        Ebook hidden = ebook(2L, "숨긴 자바 책");
        hidden.changeStatus(EbookStatus.HIDDEN);
        Ebook third = ebook(3L, "이펙티브 자바");
        given(searchClient.search(any(), eq(20), eq(20))).willReturn(new EbookSearchResult(List.of(3L, 1L, 2L), 43));
        given(ebookRepository.findAllById(List.of(3L, 1L, 2L))).willReturn(List.of(first, hidden, third));

        // when: 검색어가 있고 정렬을 고르지 않으면 관련도순. 2쪽(21번째부터)
        Page<EbookSummaryResponse> page = service.search(" 자바 ", 7L, null, PageRequest.of(1, 20));

        // then
        assertThat(page.getContent()).extracting(EbookSummaryResponse::title).containsExactly("이펙티브 자바", "자바의 정석");
        assertThat(page.getTotalElements()).isEqualTo(43);
        ArgumentCaptor<EbookSearchCondition> condition = ArgumentCaptor.forClass(EbookSearchCondition.class);
        verify(searchClient).search(condition.capture(), eq(20), eq(20));
        assertThat(condition.getValue().keyword()).isEqualTo("자바");
        assertThat(condition.getValue().categoryId()).isEqualTo(7L);
        assertThat(condition.getValue().includeDescription()).isFalse();
        assertThat(condition.getValue().matchAllTerms()).isTrue();
        assertThat(condition.getValue().statuses()).containsExactlyInAnyOrder(EbookStatus.ON_SALE, EbookStatus.STOP_SALE);
    }

    @Test
    @DisplayName("가격순처럼 다른 정렬은 검색 엔진에서 ID만 받고 정렬과 페이지 나누기는 DB가 한다")
    void search_가격순_DB정렬() {
        // given
        given(searchClient.search(any(), eq(0), eq(1000))).willReturn(new EbookSearchResult(List.of(3L, 1L), 2));
        given(ebookRepository.findByIdInAndStatusIn(anyCollection(), anyCollection(), any()))
                .willReturn(new PageImpl<>(List.of(ebook(1L, "자바의 정석"))));

        // when
        service.search("자바", null, EbookSort.PRICE_ASC, PageRequest.of(0, 20));

        // then
        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(ebookRepository).findByIdInAndStatusIn(eq(List.of(3L, 1L)), anyCollection(), captor.capture());
        assertThat(captor.getValue().getSort().getOrderFor("salePrice").isAscending()).isTrue();
        verify(ebookRepository, never()).search(anyCollection(), any(), any(), any());
    }

    @Test
    @DisplayName("검색 엔진이 아무것도 찾지 못하면 DB를 조회하지 않고 빈 페이지를 돌려준다")
    void search_일치없음_빈페이지() {
        // given
        given(searchClient.search(any(), eq(0), eq(1000))).willReturn(new EbookSearchResult(List.of(), 0));

        // when
        Page<EbookSummaryResponse> page = service.search("없는책", null, EbookSort.POPULAR, PageRequest.of(0, 20));

        // then
        assertThat(page.getTotalElements()).isZero();
        verify(ebookRepository, never()).findByIdInAndStatusIn(anyCollection(), anyCollection(), any());
    }

    @Test
    @DisplayName("검색 엔진을 쓸 수 없으면 DB의 LIKE 검색으로 넘어가고, 관련도순은 인기순으로 대신한다")
    void search_엔진장애_DB검색() {
        // given
        given(searchClient.search(any(), anyInt(), anyInt())).willThrow(new SearchUnavailableException("연결 실패"));
        given(ebookRepository.search(anyCollection(), any(), any(), any()))
                .willReturn(new PageImpl<>(List.of(ebook(1L, "자바의 정석"))));

        // when
        Page<EbookSummaryResponse> page = service.search("자바", null, null, PageRequest.of(0, 20));

        // then
        assertThat(page.getContent()).extracting(EbookSummaryResponse::title).containsExactly("자바의 정석");
        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(ebookRepository).search(anyCollection(), eq("자바"), any(), captor.capture());
        assertThat(captor.getValue().getSort().getOrderFor("salesCount").isDescending()).isTrue();
    }

    @Test
    @DisplayName("챗봇 후보 검색은 소개 글까지, 낱말이 하나만 맞아도 찾고, 판매 중인 책만 엔진 순서대로 돌려준다")
    void searchForRecommendation_엔진_소개포함() {
        // given
        Ebook stopped = ebook(2L, "판매 중지된 책");
        stopped.changeStatus(EbookStatus.STOP_SALE);
        given(searchClient.search(any(), eq(0), eq(5))).willReturn(new EbookSearchResult(List.of(2L, 1L), 2));
        given(ebookRepository.findAllById(List.of(2L, 1L))).willReturn(List.of(ebook(1L, "번아웃의 종말"), stopped));

        // when
        List<EbookSummaryResponse> candidates = service.searchForRecommendation("번아웃 위로", null, 5);

        // then
        assertThat(candidates).extracting(EbookSummaryResponse::title).containsExactly("번아웃의 종말");
        ArgumentCaptor<EbookSearchCondition> condition = ArgumentCaptor.forClass(EbookSearchCondition.class);
        verify(searchClient).search(condition.capture(), eq(0), eq(5));
        assertThat(condition.getValue().includeDescription()).isTrue();
        assertThat(condition.getValue().matchAllTerms()).isFalse();
        assertThat(condition.getValue().statuses()).containsExactly(EbookStatus.ON_SALE);
    }

    @Test
    @DisplayName("챗봇 후보 검색은 키워드 검색과 의미 검색을 둘 다 쓸 수 없을 때만 DB 검색으로 넘어간다")
    void searchForRecommendation_둘다장애_DB검색() {
        // given
        given(searchClient.search(any(), anyInt(), anyInt())).willThrow(new SearchUnavailableException("연결 실패"));
        given(vectorClient.searchSimilar(any(), any(), anyInt())).willThrow(new SearchUnavailableException("연결 실패"));
        given(ebookRepository.searchIncludingDescription(anyCollection(), any(), any(), any()))
                .willReturn(new PageImpl<>(List.of(ebook(1L, "번아웃의 종말"))));

        // when, then
        assertThat(service.searchForRecommendation("번아웃", null, 5)).extracting(EbookSummaryResponse::title)
                .containsExactly("번아웃의 종말");
    }

    @Test
    @DisplayName("챗봇 후보는 키워드 검색과 의미 검색 결과를 번갈아 놓고, 양쪽에 다 있는 책은 한 번만 넣는다")
    void searchForRecommendation_하이브리드_번갈아() {
        // given: 키워드 검색은 1, 2, 3을, 의미 검색은 4, 2, 5를 찾았다
        given(searchClient.search(any(), eq(0), eq(4))).willReturn(new EbookSearchResult(List.of(1L, 2L, 3L), 3));
        given(vectorClient.searchSimilar("퇴사하고 싶을 때", EnumSet.of(EbookStatus.ON_SALE), 4)).willReturn(List.of(4L, 2L, 5L));
        given(ebookRepository.findAllById(List.of(1L, 4L, 2L, 3L)))
                .willReturn(List.of(ebook(1L, "책1"), ebook(2L, "책2"), ebook(3L, "책3"), ebook(4L, "책4")));

        // when: 후보는 4권까지
        List<EbookSummaryResponse> candidates = service.searchForRecommendation("퇴사하고 싶을 때", null, 4);

        // then: 키워드 1위, 의미 1위, 키워드 2위(의미 2위와 같은 책), 키워드 3위
        assertThat(candidates).extracting(EbookSummaryResponse::title).containsExactly("책1", "책4", "책2", "책3");
    }

    @Test
    @DisplayName("키워드 검색이 죽어도 의미 검색 결과로 답하고, 의미 검색이 죽어도 키워드 검색 결과로 답한다")
    void searchForRecommendation_한쪽장애_남은쪽으로() {
        // given: 키워드 검색 장애, 의미 검색은 정상
        given(searchClient.search(any(), anyInt(), anyInt())).willThrow(new SearchUnavailableException("연결 실패"));
        given(vectorClient.searchSimilar(any(), any(), anyInt())).willReturn(List.of(7L));
        given(ebookRepository.findAllById(List.of(7L))).willReturn(List.of(ebook(7L, "의미로 찾은 책")));

        // when, then
        assertThat(service.searchForRecommendation("쉬고 싶다", null, 5)).extracting(EbookSummaryResponse::title)
                .containsExactly("의미로 찾은 책");
        verify(ebookRepository, never()).searchIncludingDescription(anyCollection(), any(), any(), any());
    }

    @Test
    @DisplayName("분류로 좁힌 의미 검색은 넉넉히 받아 그 분류의 책만 남긴다")
    void searchForRecommendation_의미검색_분류거르기() {
        // given: 의미 검색이 찾은 8, 9 중 9번만 7번 분류다
        Ebook other = ebook(8L, "다른 분류 책");
        ReflectionTestUtils.setField(other, "categoryId", 3L);
        Ebook inCategory = ebook(9L, "그 분류 책");
        ReflectionTestUtils.setField(inCategory, "categoryId", 7L);
        given(searchClient.search(any(), anyInt(), anyInt())).willReturn(new EbookSearchResult(List.of(), 0));
        given(vectorClient.searchSimilar(any(), any(), eq(15))).willReturn(List.of(8L, 9L));
        given(ebookRepository.findAllById(List.of(8L, 9L))).willReturn(List.of(other, inCategory));
        given(ebookRepository.findAllById(List.of(9L))).willReturn(List.of(inCategory));

        // when
        List<EbookSummaryResponse> candidates = service.searchForRecommendation("쉬고 싶다", 7L, 5);

        // then: 분류로 좁힐 때는 후보 수의 3배(15)를 받아 거른다
        assertThat(candidates).extracting(EbookSummaryResponse::title).containsExactly("그 분류 책");
    }

    @Test
    @DisplayName("정렬을 고르지 않으면 검색어가 있을 때 관련도순, 없을 때 인기순이고, 검색어 없는 관련도순은 인기순으로 바꾼다")
    void 정렬_기본값() {
        // when, then
        assertThat(EbookSort.orDefault(null, "자바")).isEqualTo(EbookSort.RELEVANCE);
        assertThat(EbookSort.orDefault(null, " ")).isEqualTo(EbookSort.POPULAR);
        assertThat(EbookSort.orDefault(EbookSort.RELEVANCE, null)).isEqualTo(EbookSort.POPULAR);
        assertThat(EbookSort.orDefault(EbookSort.PRICE_ASC, "자바")).isEqualTo(EbookSort.PRICE_ASC);
    }

    private Ebook ebook(Long id, String title) {
        Ebook ebook = EbookFixture.ebook("97800000" + String.format("%05d", id), title, 10000, 9000);
        ReflectionTestUtils.setField(ebook, "id", id);
        return ebook;
    }
}
