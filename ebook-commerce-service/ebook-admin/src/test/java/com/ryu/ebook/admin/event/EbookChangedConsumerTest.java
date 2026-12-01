package com.ryu.ebook.admin.event;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.ryu.ebook.ebook.EbookFixture;
import com.ryu.ebook.ebook.domain.Ebook;
import com.ryu.ebook.ebook.repository.EbookRepository;
import com.ryu.ebook.ebook.search.EbookSearchClient;
import com.ryu.ebook.ebook.search.SearchUnavailableException;
import com.ryu.ebook.ebook.vector.EbookVectorClient;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class EbookChangedConsumerTest {

    private final EbookRepository ebookRepository = mock(EbookRepository.class);
    private final EbookSearchClient searchClient = mock(EbookSearchClient.class);
    private final EbookVectorClient vectorClient = mock(EbookVectorClient.class);
    private final EbookChangedConsumer consumer = new EbookChangedConsumer(ebookRepository, searchClient, vectorClient);
    private final Ebook ebook = EbookFixture.ebook("9780000000901", "자바의 정석", 10000, 9000);

    @Test
    @DisplayName("이벤트의 ID로 DB에서 전자책을 다시 읽어 검색 색인과 임베딩을 각각 갱신한다")
    void 이벤트_DB재조회_색인() {
        // given
        given(ebookRepository.findById(10L)).willReturn(Optional.of(ebook));

        // when
        consumer.indexForSearch("{\"ebookId\":10}");
        consumer.indexForVector("{\"ebookId\":10}");

        // then
        verify(searchClient).index(List.of(ebook));
        verify(vectorClient).index(List.of(ebook));
    }

    @Test
    @DisplayName("없는 전자책의 이벤트는 다시 시도해도 소용없으므로 예외 없이 건너뛴다")
    void 없는전자책_건너뜀() {
        // given
        given(ebookRepository.findById(99L)).willReturn(Optional.empty());

        // when
        consumer.indexForSearch("{\"ebookId\":99}");

        // then
        verifyNoInteractions(searchClient);
    }

    @Test
    @DisplayName("색인에 실패하면 예외를 그대로 던진다. 삼키면 읽은 위치가 커밋되어 이벤트를 잃는다")
    void 색인실패_예외전파() {
        // given
        given(ebookRepository.findById(10L)).willReturn(Optional.of(ebook));
        willThrow(new SearchUnavailableException("연결 실패")).given(searchClient).index(anyCollection());

        // when, then
        assertThatThrownBy(() -> consumer.indexForSearch("{\"ebookId\":10}"))
                .isInstanceOf(SearchUnavailableException.class);
    }
}
